# pgvz-editor Android live agent. Executed inside the game's own IronPython scope.
# A MonoMod detour on Lawn.Board.Update runs queued mutations on the real game
# thread; the WebSocket handler itself only enqueues work and reads snapshots.
import clr, System, traceback, os, re, shutil, time, random
import Sexy, Lawn
clr.AddReference('MonoMod.RuntimeDetour')
from MonoMod.RuntimeDetour import Hook

if '_PGVZ' not in globals():

    def _pgvz_seed(value):
        return System.Enum.ToObject(Lawn.SeedType, int(value))

    def _pgvz_zombie(value):
        return System.Enum.ToObject(Lawn.ZombieType, int(value))

    def _pgvz_fill(board, line, seed, imitater, horizontal):
        created = []
        limit = 9 if horizontal else 6
        for index in range(limit):
            col = index if horizontal else line
            row = line if horizontal else index
            try:
                reason = board.CanPlantAt(col, row, _pgvz_seed(seed), False)
                if int(reason) != 0:
                    continue
                plant = board.AddPlant(col, row, _pgvz_seed(seed), _pgvz_seed(imitater if imitater >= 0 else -1))
                if plant is not None:
                    created.append(plant)
                    _PGVZ['known'].add(plant)
            except Exception:
                pass
        return created

    def _pgvz_auto_ladder(board):
        try:
            ladders = set()
            for gi in board.mGridItems:
                if gi is not None and not gi.mDead and int(gi.mGridItemType) == 3:
                    ladders.add((int(gi.mGridX), int(gi.mGridY)))
            for p in list(board.mPlants):
                if p is None or p.mDead or int(p.mSeedType) != 30:
                    continue
                row = int(p.mRow)
                if row not in (0, 1, 4, 5):
                    continue
                col = int(p.mPlantCol)
                if col < 0 or col >= 9 or (col, row) in ladders:
                    continue
                board.AddALadder(col, row)
                ladders.add((col, row))
                _PGVZ['rows_filled'] += 1
                _PGVZ['message'] = '自动梯子：已为南瓜壳加上梯子'
        except Exception as e:
            _PGVZ['auto_error'] = str(e)

    def _pgvz_auto_row(board):
        S = _PGVZ
        current = [p for p in list(board.mPlants) if p is not None and not p.mDead]
        if not S['row_on']:
            S['known'] = set(current)
            S['row_on'] = True
            return
        S['known'] = set(p for p in S['known'] if p is not None and not p.mDead)
        fresh = [p for p in current if p not in S['known']]
        for p in fresh:
            S['known'].add(p)
            try:
                row = int(p.mRow)
                if row < 0 or row > 5:
                    continue
                created = _pgvz_fill(board, row, int(p.mSeedType), int(p.mImitaterType), True)
                if created:
                    S['rows_filled'] += len(created)
                    S['message'] = '整行复制：手动种下 1 株后自动补齐 %d 株' % len(created)
            except Exception as e:
                S['auto_error'] = str(e)

    def _pgvz_do(action, a):
        S = _PGVZ
        app = Sexy.GlobalStaticVars.gLawnApp
        b = app.mBoard
        if action == 'set_toggles':
            S['flags'] = {'purple': bool(a.get('purple', False)), 'infinite_sun': bool(a.get('infinite_sun', False)), 'auto_ladder': bool(a.get('auto_ladder', False)), 'auto_row': bool(a.get('auto_row', False))}
            return '实时开关已同步'
        if b is None:
            raise Exception('当前不在关卡内，无法执行游戏内操作。请先进入任意关卡。')
        if action == 'set_slot':
            bank = b.mSeedBank
            packets = None if bank is None else bank.mSeedPackets
            if packets is None:
                raise Exception('当前关卡没有可用卡槽')
            slot = int(a.get('slot', -1)); num = int(bank.mNumPackets)
            if slot < 0 or slot >= num or slot >= len(packets):
                raise Exception('卡槽序号无效（当前有 %d 个卡槽）' % num)
            packet = packets[slot]
            if packet is None:
                raise Exception('该卡槽为空')
            seed = int(a.get('seed', 0)); imitate = int(a.get('imitater', -1))
            packet.SetPacketType(_pgvz_seed(seed), _pgvz_seed(imitate if imitate >= 0 else -1))
            return '阵容已修改：卡槽 %d 已应用' % (slot + 1)
        if action == 'plant_row':
            row = max(0, min(5, int(a.get('row', 0))))
            created = _pgvz_fill(b, row, int(a.get('seed', 0)), int(a.get('imitater', -1)), True)
            return ('整行种植：已种下 %d 株' % len(created)) if created else '整行种植：这一行没有可种的位置'
        if action == 'plant_column':
            col = max(0, min(8, int(a.get('column', 0))))
            created = _pgvz_fill(b, col, int(a.get('seed', 0)), int(a.get('imitater', -1)), False)
            return ('整列种植：已种下 %d 株' % len(created)) if created else '整列种植：这一列没有可种的位置'
        if action == 'spawn':
            zombie = int(a.get('zombie_type', 0)); count = max(1, min(80, int(a.get('count', 1))))
            pattern = str(a.get('pattern', 'single')).lower(); single_row = max(0, min(5, int(a.get('row', 0))))
            done = 0; last = ''
            for i in range(count):
                row = single_row
                if pattern == 'uniform':
                    row = i % 6
                elif pattern == 'random':
                    row = random.randrange(6)
                try:
                    result = b.AddZombieInRow(_pgvz_zombie(zombie), row, 0)
                    if result is not None:
                        done += 1
                except Exception as e:
                    last = str(e)
            if done < count and last:
                raise Exception('自定义出怪：成功生成 %d / %d 只；失败原因：%s' % (done, count, last))
            return '自定义出怪：成功生成 %d / %d 只' % (done, count)
        if action == 'clear_zombies':
            b.RemoveAllZombies()
            return '已清除场上全部僵尸'
        if action == 'set_sun':
            b.mSunMoney = int(a.get('amount', 9990))
            return str(b.mSunMoney)
        if action == 'fill_lineup':
            bank = b.mSeedBank
            packets = None if bank is None else bank.mSeedPackets
            if packets is None:
                raise Exception('当前关卡没有可用卡槽')
            seed = int(a.get('seed', 0)); written = 0
            for i in range(min(int(bank.mNumPackets), len(packets))):
                packet = packets[i]
                if packet is not None:
                    packet.SetPacketType(_pgvz_seed(seed), _pgvz_seed(-1)); written += 1
            if written == 0:
                raise Exception('当前关卡没有可写的实时卡槽')
            return str(written)
        if action == 'save_lineup':
            info = app.mPlayerInfo
            cards = info.mCardGroup[0].mCardInfo
            bank = b.mSeedBank
            packets = None if bank is None else bank.mSeedPackets
            if cards is None or packets is None:
                raise Exception('当前游戏版本没有可用的卡组/玩家存档字段，无法保存阵容。')
            if bool(b.HasConveyorBeltSeedBank()):
                raise Exception('传送带/特殊出卡关卡没有固定自选卡槽，不能把传送带卡牌保存为卡组。请在普通自选卡关卡使用。')
            data_dir = os.path.join(os.getcwd(), 'docs', 'userdata')
            if not os.path.isdir(data_dir):
                raise Exception('找不到游戏存档目录：' + data_dir)
            stamp = time.strftime('%Y%m%d-%H%M%S') + ('-%d' % random.randrange(1000))
            backup_dir = os.path.join(os.getcwd(), 'backups', stamp)
            os.makedirs(backup_dir)
            count_files = 0
            for fn in os.listdir(data_dir):
                low = fn.lower()
                if low == 'users.dat' or (low.startswith('user') and low.endswith('.dat') and len(low) > 8 and low[4:-4].isdigit()):
                    src = os.path.join(data_dir, fn)
                    if os.path.isfile(src):
                        shutil.copy2(src, os.path.join(backup_dir, fn)); count_files += 1
            if count_files == 0:
                raise Exception('保存阵容前备份失败：没有找到可备份的玩家文件')
            written = 0; num = min(int(bank.mNumPackets), len(packets))
            for i in range(len(cards)):
                card = cards[i]
                if card is None:
                    continue
                packet = packets[i] if i < num else None
                ptype = -1 if packet is None else int(packet.mPacketType)
                if packet is not None and ptype >= 0:
                    imitate = int(packet.mImitaterType)
                    card.Init(_pgvz_seed(ptype), _pgvz_seed(imitate))
                    written += 1
                else:
                    card.Init()
            ok = app.WriteCurrentUserConfig()
            if ok is False:
                raise Exception('游戏返回保存失败（WriteCurrentUserConfig=false）。备份位于 backups/%s' % stamp)
            return '已备份 %d 个玩家文件到 backups/%s；已保存 %d 张卡牌到游戏卡组 1，游戏已写入玩家存档。' % (count_files, stamp, written)
        raise Exception('未知动作：' + str(action))

    def _pgvz_call(action, args=None, timeout=2.0):
        S = _PGVZ
        S['seq'] += 1; rid = S['seq']
        S['queue'].append((rid, str(action), args or {}))
        if not S['installed']:
            # The game is paused by the OS while the editor Activity is in
            # front; a watching thread will install the Update detour only
            # once the game is actually ticking again.
            S['queue'].pop()
            return _pgvz_do(str(action), args or {})
        started = time.time()
        deadline = started + float(timeout)
        # While the editor is foreground the Android game's Update loop is
        # paused by the OS. In that case no other thread can touch its object
        # graph, so the WebSocket thread may apply the action directly. When
        # the game is foreground (or the optional overlay is used), the main
        # thread picks the queued action up within one frame.
        while rid not in S['results'] and time.time() < deadline and time.time() - started < 0.42:
            time.sleep(0.008)
        if rid not in S['results']:
            removed = False
            for qi in range(len(S['queue'])):
                if S['queue'][qi][0] == rid:
                    S['queue'].pop(qi); removed = True; break
            if removed:
                return _pgvz_do(str(action), args or {})
            while rid not in S['results'] and time.time() < deadline:
                time.sleep(0.008)
        if rid not in S['results']:
            raise Exception('游戏主线程响应超时，请确认游戏正在运行并已进入对局')
        msg, err = S['results'].pop(rid)
        if err:
            raise Exception(err)
        return msg

    def _pgvz_status():
        S = _PGVZ
        try:
            app = Sexy.GlobalStaticVars.gLawnApp
            info = app.mPlayerInfo
            b = app.mBoard
            f = S['flags']
            flags = ','.join('1' if f[k] else '0' for k in ('purple', 'infinite_sun', 'auto_ladder', 'auto_row'))
            if b is None:
                return 'scene=%s|board=0|sun=0|plants=0|zombies=0|coins=%s|flags=%s|packets=' % (app.mGameScene, info.mCoins, flags)
            packets = ''
            bank = b.mSeedBank
            if bank is not None and bank.mSeedPackets is not None:
                parts = []
                for i in range(min(int(bank.mNumPackets), len(bank.mSeedPackets), 10)):
                    p = bank.mSeedPackets[i]
                    if p is not None and int(p.mPacketType) >= 0:
                        parts.append('%d:%d:%d' % (i, int(p.mPacketType), int(p.mImitaterType)))
                packets = ','.join(parts)
            return 'scene=%s|board=1|sun=%s|plants=%s|zombies=%s|coins=%s|flags=%s|packets=%s' % (app.mGameScene, b.mSunMoney, len(b.mPlants), len(b.mZombies), info.mCoins, flags, packets)
        except Exception as e:
            return 'ok=0|error=' + str(e)

    def _pgvz_install():
        S = _PGVZ
        if S['installed']:
            return 'ALREADY'
        lawn = [a for a in System.AppDomain.CurrentDomain.GetAssemblies() if str(a.GetName().Name) == 'Lawn'][0]
        bt = lawn.GetType('Lawn.Board')
        flags = System.Reflection.BindingFlags.Public | System.Reflection.BindingFlags.NonPublic | System.Reflection.BindingFlags.Instance | System.Reflection.BindingFlags.Static
        target = [m for m in bt.GetMethods(flags) if str(m.Name) == 'Update' and len(m.GetParameters()) == 0][0]
        origt = System.Action[System.Object]
        def tick(self):
            S = _PGVZ
            try:
                app = Sexy.GlobalStaticVars.gLawnApp
                b = app.mBoard
                if b is not S['last_board']:
                    S['last_board'] = b
                    S['known'] = set()
                    S['row_on'] = False
                while S['queue']:
                    rid, action, args = S['queue'].pop(0)
                    try:
                        msg = _pgvz_do(action, args); S['results'][rid] = (msg, '')
                    except Exception as e:
                        S['results'][rid] = ('', str(e))
                if S['flags']['purple']:
                    if not S['orig_known']:
                        S['orig_easy'] = bool(app.mEasyPlantingCheat); S['orig_known'] = True
                    if not app.mEasyPlantingCheat:
                        app.mEasyPlantingCheat = True
                    S['purple_was'] = True
                elif S['purple_was']:
                    app.mEasyPlantingCheat = S['orig_easy']; S['purple_was'] = False
                if b is not None and S['flags']['infinite_sun']:
                    b.mSunMoney = 9990
                if b is not None and S['flags']['auto_ladder']:
                    _pgvz_auto_ladder(b)
                if b is not None and S['flags']['auto_row']:
                    _pgvz_auto_row(b)
            except Exception as e:
                S['tick_error'] = str(e)
            return S['orig'](self)
        S['tick'] = tick
        raw = origt(tick)
        E = System.Reflection.Emit
        dm = E.DynamicMethod('PgvzAgentTick', System.Void, System.Array[System.Type]([System.Object]), clr.GetClrType(System.Object).Module, True)
        il = dm.GetILGenerator(); op = E.OpCodes
        il.Emit(op.Call, clr.GetClrType(System.AppDomain).GetProperty('CurrentDomain').GetGetMethod())
        il.Emit(op.Ldstr, 'pgvz.editor.agent.board.handler')
        il.Emit(op.Callvirt, clr.GetClrType(System.AppDomain).GetMethod('GetData', System.Array[System.Type]([System.String])))
        il.Emit(op.Castclass, raw.GetType()); il.Emit(op.Ldarg_0); il.Emit(op.Callvirt, raw.GetType().GetMethod('Invoke')); il.Emit(op.Ret)
        d = dm.CreateDelegate(origt)
        System.AppDomain.CurrentDomain.SetData('pgvz.editor.agent.board.handler', raw)
        h = Hook(target, d)
        gen = [m for m in h.GetType().GetMethods() if str(m.Name) == 'GenerateTrampoline' and m.IsGenericMethodDefinition][0]
        S['orig'] = gen.MakeGenericMethod(origt).Invoke(h, None)
        S['hook'] = h; S['dm'] = d; S['installed'] = True
        return 'AGENT_OK'

    def _pgvz_watch():
        # Never patch while the Android game is paused in the background.
        # Wait until its own update loop advances, then install the detour
        # from this watcher thread while the game is foreground and active.
        last = None
        while not _PGVZ['installed']:
            try:
                b = Sexy.GlobalStaticVars.gLawnApp.mBoard
                current = None if b is None else int(b.mMainCounter)
                if current is not None and last is not None and current != last:
                    _pgvz_install()
                    return
                last = current
            except Exception:
                pass
            time.sleep(0.12)

    _PGVZ = {'installed': False, 'watching': False, 'flags': {'purple': False, 'infinite_sun': False, 'auto_ladder': False, 'auto_row': False}, 'queue': [], 'results': {}, 'seq': 0, 'orig': lambda s: None, 'orig_easy': False, 'orig_known': False, 'purple_was': False, 'last_board': None, 'known': set(), 'row_on': False, 'rows_filled': 0, 'message': '', 'error': '', 'tick_error': '', 'auto_error': ''}

if not _PGVZ['installed'] and not _PGVZ['watching']:
    _PGVZ['watching'] = True
    import threading
    threading.Thread(target=_pgvz_watch, name='pgvz-editor-agent-watch', daemon=True).start()
