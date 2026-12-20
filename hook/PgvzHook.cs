// pgvz-editor runtime hook for Plant Girls vs. Zombies 1.3.1 (.NET 6, x64).
// Loaded by the game through DOTNET_STARTUP_HOOKS. It only changes live,
// in-memory game objects for the current launch; it never writes game files.
using System;
using System.Collections;
using System.Collections.Concurrent;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Reflection;
using System.Runtime.Loader;
using System.Text;
using System.Threading;

internal static class StartupHook
{
    public static void Initialize()
    {
        try
        {
            // Runtime-detour helpers are shipped next to this hook. Startup
            // hooks are not dependency-probed from the hook's own directory.
            string here = Path.GetDirectoryName(typeof(StartupHook).Assembly.Location);
            AssemblyLoadContext.Default.Resolving += (context, name) =>
            {
                string candidate = Path.Combine(here, name.Name + ".dll");
                return File.Exists(candidate) ? context.LoadFromAssemblyPath(candidate) : null;
            };
            Assembly.LoadFrom(Path.Combine(here, "MonoMod.RuntimeDetour.dll"));
            PgvzEditorHook.Engine.Start();
        }
        catch (Exception ex)
        {
            // Never take the game down because diagnostics failed.
            try
            {
                string ipc = Environment.GetEnvironmentVariable("PGVZ_EDITOR_IPC_DIR");
                if (!string.IsNullOrEmpty(ipc))
                    File.AppendAllText(Path.Combine(ipc, "init-error.log"), ex.ToString() + "\n");
            }
            catch { }
        }
    }
}

namespace PgvzEditorHook
{
    internal static class Engine
    {
        private const BindingFlags All = BindingFlags.Instance | BindingFlags.Static | BindingFlags.Public | BindingFlags.NonPublic;
        private const int MaxColumns = 9;
        private const int MaxRows = 6;
        private const int SunTarget = 9990;
        private static readonly int[] LandRows = { 0, 1, 4, 5 };
        private static readonly Dictionary<string, FieldInfo> FieldCache = new Dictionary<string, FieldInfo>();
        private static readonly Dictionary<string, MethodInfo> MethodCache = new Dictionary<string, MethodInfo>();
        private static readonly HashSet<object> KnownPlants = new HashSet<object>(ReferenceEqualityComparer.Instance);
        private static readonly Random Rng = new Random();
        private static readonly UTF8Encoding Utf8 = new UTF8Encoding(false);
        private static readonly object LogLock = new object();
        private static readonly ConcurrentQueue<PendingAction> Actions = new ConcurrentQueue<PendingAction>();

        private static string _dir = "";
        private static string _cmdPath = "";
        private static string _statePath = "";
        private static string _logPath = "";
        private static int _logBudget = 300;
        private static Type _lawnAppType;
        private static FieldInfo _globalAppField;
        private static bool _ready;
        private static bool _boardReady;
        private static object _lastBoard;
        private static volatile bool _purple;
        private static volatile bool _infiniteSun;
        private static volatile bool _autoLadder;
        private static volatile bool _autoRow;
        private static bool _originalEasyKnown;
        private static bool _originalEasy;
        private static bool _purpleApplied;
        private static bool _autoRowWasOn;
        private static int _lastSeq;
        private static string _message = "hook loaded";
        private static string _error = "";
        private static long _tick;
        private static int _treesPlanted;
        private static bool _patched;
        private static bool _inMainTick;
        private static Action<object, object> _originalMainUpdate;

        private sealed class PendingAction
        {
            public string Action;
            public Dictionary<string, string> Values;
        }

        public static void Start()
        {
            _dir = Environment.GetEnvironmentVariable("PGVZ_EDITOR_IPC_DIR");
            if (string.IsNullOrWhiteSpace(_dir)) return;
            Directory.CreateDirectory(_dir);
            _cmdPath = Path.Combine(_dir, "command.txt");
            _statePath = Path.Combine(_dir, "state.txt");
            _logPath = Path.Combine(_dir, "hook.log");
            Log("hook Initialize, pid=" + System.Diagnostics.Process.GetCurrentProcess().Id);
            var thread = new Thread(Run) { IsBackground = true, Name = "pgvz-editor-memory-hook" };
            thread.Start();
        }

        private static void Log(string text)
        {
            try
            {
                if (_logBudget-- <= 0) return;
                lock (LogLock)
                    File.AppendAllText(_logPath, DateTime.Now.ToString("HH:mm:ss.fff", CultureInfo.InvariantCulture) + " " + text + "\n", Utf8);
            }
            catch { }
        }

        private static void Run()
        {
            while (true)
            {
                if (!_patched)
                {
                    try { InstallMainThreadPatch(); }
                    catch (Exception ex) { Log("Harmony patch failed: " + OneLine(ex.ToString())); _error = "主线程挂钩失败：" + OneLine(ex.Message); }
                }
                try { Tick(); }
                catch (Exception ex)
                {
                    _error = "hook: " + ex.GetType().Name + ": " + OneLine(ex.Message);
                    Log(_error);
                }
                try { WriteState(); } catch { }
                Thread.Sleep(70);
            }
        }

        private static void InstallMainThreadPatch()
        {
            Type mainType = FindGameType("Sexy.Main");
            if (mainType == null) return;
            MethodInfo target = FindMethod(mainType, "Update", 1);
            if (target == null) return;
            Assembly detourAssembly = null;
            foreach (Assembly a in AppDomain.CurrentDomain.GetAssemblies())
                if (a.GetName().Name == "MonoMod.RuntimeDetour") { detourAssembly = a; break; }
            if (detourAssembly == null)
                detourAssembly = Assembly.LoadFrom(Path.Combine(Path.GetDirectoryName(typeof(Engine).Assembly.Location), "MonoMod.RuntimeDetour.dll"));
            Type detourType = detourAssembly.GetType("MonoMod.RuntimeDetour.NativeDetour", true);
            Type configType = detourAssembly.GetType("MonoMod.RuntimeDetour.NativeDetourConfig", true);
            object config = Activator.CreateInstance(configType);
            // Do not detour until a callable trampoline for the original is ready.
            configType.GetField("ManualApply").SetValue(config, true);
            ConstructorInfo ctor = detourType.GetConstructor(new[] { typeof(MethodBase), typeof(MethodBase), configType });
            if (ctor == null) throw new MissingMethodException(detourType.FullName, ".ctor(MethodBase, MethodBase, NativeDetourConfig)");
            MethodInfo prefix = typeof(Engine).GetMethod("MainThreadUpdate", BindingFlags.Static | BindingFlags.Public);
            object detour = ctor.Invoke(new object[] { target, prefix, config });
            try
            {
                MethodInfo generator = null;
                foreach (MethodInfo candidate in detourType.GetMethods(BindingFlags.Public | BindingFlags.Instance))
                    if (candidate.Name == "GenerateTrampoline" && candidate.IsGenericMethodDefinition && candidate.GetParameters().Length == 0) generator = candidate;
                if (generator == null) throw new MissingMethodException("NativeDetour.GenerateTrampoline<T>() not found");
                Type delegateType = typeof(Action<,>).MakeGenericType(typeof(object), typeof(object));
                object original = generator.MakeGenericMethod(delegateType).Invoke(detour, null);
                _originalMainUpdate = original as Action<object, object>;
                if (_originalMainUpdate == null) throw new InvalidCastException("Trampoline was not an Action<object, object>");
                Log("NativeDetour trampoline prepared for Sexy.Main.Update(GameTime)");
            }
            catch (Exception ex)
            {
                Log("NativeDetour trampoline unavailable: " + OneLine(ex.ToString()));
                _error = "无法创建原方法跳板：" + OneLine((ex.InnerException ?? ex).Message);
                return;
            }
            PropertyInfo applied = detourType.GetProperty("IsApplied");
            if (applied == null || !(bool)applied.GetValue(detour, null))
                detourType.GetMethod("Apply", Type.EmptyTypes).Invoke(detour, null);
            _patched = true;
            Log("MonoMod NativeDetour attached to Sexy.Main.Update(GameTime)");
        }

        // Runs at the beginning of the game's own update loop. Every gameplay
        // object mutation is executed here (main thread), never from IPC thread.
        public static void MainThreadUpdate(object self, object gameTime)
        {
            if (!_inMainTick && _patched)
            {
                _inMainTick = true;
                try { MainTick(); }
                catch (Exception ex)
                {
                    _error = "主线程操作失败：" + OneLine((ex.InnerException ?? ex).Message);
                    Log(_error);
                }
                finally { _inMainTick = false; }
            }
            Action<object, object> original = _originalMainUpdate;
            if (original != null) original(self, gameTime);
        }

        private static void MainTick()
        {
            object app = _globalAppField == null ? null : _globalAppField.GetValue(null);
            if (app == null || _lawnAppType == null || !_lawnAppType.IsInstanceOfType(app)) return;
            _ready = true;
            object board = GetF(app, "mBoard");
            _boardReady = board != null;
            if (!ReferenceEquals(board, _lastBoard))
            {
                _lastBoard = board;
                KnownPlants.Clear();
                _autoRowWasOn = false;
                if (board != null) _message = "已进入新的对局，内存修改已就绪";
            }
            if (!_originalEasyKnown)
            {
                _originalEasy = GetBool(app, "mEasyPlantingCheat");
                _originalEasyKnown = true;
            }
            // Built-in Easy Planting flag: bypasses PlantingRequirementsMet()
            // for upgrade/purple cards and bypasses cost/cooldown in CanPickUp().
            if (_purple)
            {
                if (!GetBool(app, "mEasyPlantingCheat")) SetF(app, "mEasyPlantingCheat", true);
                _purpleApplied = true;
            }
            else if (_purpleApplied)
            {
                SetF(app, "mEasyPlantingCheat", _originalEasy);
                _purpleApplied = false;
            }
            if (board != null && _infiniteSun) SetF(board, "mSunMoney", SunTarget);

            PendingAction pending;
            while (Actions.TryDequeue(out pending))
            {
                if (board == null && pending.Action != "debug_start" && pending.Action != "debug_loadsave")
                {
                    _message = "";
                    _error = "当前不在关卡内，无法执行游戏内操作。请先进入任意关卡。";
                    continue;
                }
                DoAction(pending.Action, pending.Values, board);
            }
            if (board != null)
            {
                if (_autoLadder) ApplyAutoLadder(board);
                if (_autoRow) ApplyAutoRow(board);
            }
        }

        private static void Tick()
        {
            _tick++;
            if (_lawnAppType == null)
            {
                _lawnAppType = FindGameType("Lawn.LawnApp");
                var globals = FindGameType("Sexy.GlobalStaticVars");
                if (globals != null) _globalAppField = Field(globals, "gSexyAppBase");
            }
            object app = null;
            if (_globalAppField != null)
            {
                app = _globalAppField.GetValue(null);
                if (app != null && _lawnAppType != null && !_lawnAppType.IsInstanceOfType(app)) app = null;
            }
            _ready = app != null;
            object board = _ready ? GetF(app, "mBoard") : null;
            _boardReady = board != null;
            Dictionary<string, string> kv = null;
            if (File.Exists(_cmdPath))
            {
                try
                {
                    kv = ReadCommand(_cmdPath);
                    File.Delete(_cmdPath);
                }
                catch (Exception ex)
                {
                    _error = "读取命令失败: " + OneLine(ex.Message);
                    kv = null;
                }
            }
            if (kv != null)
            {
                _error = "";
                int seq;
                if (int.TryParse(Value(kv, "seq", "0"), out seq)) _lastSeq = seq;
                _purple = Bool(kv, "purple", _purple);
                _infiniteSun = Bool(kv, "infinite_sun", _infiniteSun);
                _autoLadder = Bool(kv, "auto_ladder", _autoLadder);
                _autoRow = Bool(kv, "auto_row", _autoRow);
                string requested = Value(kv, "action", "");
                if (requested.Length > 0)
                    Actions.Enqueue(new PendingAction { Action = requested, Values = kv });
            }
        }

        private static Dictionary<string, string> ReadCommand(string path)
        {
            var result = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
            foreach (string line in File.ReadAllLines(path, Utf8))
            {
                if (line.Length == 0) continue;
                int at = line.IndexOf('=');
                if (at <= 0) continue;
                result[line.Substring(0, at).Trim()] = line.Substring(at + 1).Trim();
            }
            return result;
        }

        private static string Value(Dictionary<string, string> kv, string key, string fallback)
        {
            string value;
            return kv != null && kv.TryGetValue(key, out value) ? value : fallback;
        }

        private static bool Bool(Dictionary<string, string> kv, string key, bool fallback)
        {
            string value = Value(kv, key, "");
            if (value == "1" || string.Equals(value, "true", StringComparison.OrdinalIgnoreCase)) return true;
            if (value == "0" || string.Equals(value, "false", StringComparison.OrdinalIgnoreCase)) return false;
            return fallback;
        }

        private static int Int(Dictionary<string, string> kv, string key, int fallback)
        {
            int value;
            return int.TryParse(Value(kv, key, ""), NumberStyles.Integer, CultureInfo.InvariantCulture, out value) ? value : fallback;
        }

        private static void DoAction(string action, Dictionary<string, string> kv, object board)
        {
            _message = "";
            if (action == "debug_start")
            {
                try
                {
                    object liveApp = _globalAppField == null ? null : _globalAppField.GetValue(null);
                    var modeType = FindGameType("Lawn.GameMode");
                    var preNewGame = FindMethod(liveApp.GetType(), "PreNewGame", 2);
                    if (modeType == null || preNewGame == null) { _error = "未找到开始关卡的方法"; return; }
                    preNewGame.Invoke(liveApp, new object[] { Enum.ToObject(modeType, Int(kv, "mode", 0)), false });
                    _message = "已请求开始测试模式";
                }
                catch (Exception ex) { _error = "开始测试模式失败：" + OneLine((ex.InnerException ?? ex).Message); }
                return;
            }
            if (action == "debug_newgame")
            {
                try
                {
                    object liveApp = _globalAppField == null ? null : _globalAppField.GetValue(null);
                    var newGame = FindMethod(liveApp.GetType(), "NewGame", 0);
                    if (newGame == null) { _error = "未找到 NewGame 方法"; return; }
                    newGame.Invoke(liveApp, null);
                    _message = "已调用 NewGame 进入选卡界面";
                }
                catch (Exception ex) { _error = "NewGame 失败：" + OneLine((ex.InnerException ?? ex).Message); }
                return;
            }
            if (action == "debug_loadsave")
            {
                try
                {
                    object liveApp = _globalAppField == null ? null : _globalAppField.GetValue(null);
                    var tryLoad = FindMethod(liveApp.GetType(), "TryLoadGame", 0);
                    if (tryLoad == null) { _error = "未找到 TryLoadGame 方法"; return; }
                    object loaded = tryLoad.Invoke(liveApp, null);
                    _message = "尝试读取进行中的存档：" + loaded;
                }
                catch (Exception ex) { _error = "读取进行中的存档失败：" + OneLine((ex.InnerException ?? ex).Message); }
                return;
            }
            if (action == "spawn")
            {
                int type = Int(kv, "zombie_type", 0);
                int count = Math.Max(1, Math.Min(80, Int(kv, "count", 1)));
                string pattern = Value(kv, "pattern", "single").ToLowerInvariant();
                int singleRow = Math.Max(0, Math.Min(5, Int(kv, "row", 0)));
                var zombieType = FindGameType("Lawn.ZombieType");
                var method = FindMethod(board.GetType(), "AddZombieInRow", 3);
                if (zombieType == null || method == null) { _error = "未找到游戏出怪方法"; return; }
                int done = 0;
                string last = "";
                for (int i = 0; i < count; i++)
                {
                    int row = singleRow;
                    if (pattern == "uniform") row = i % 6;
                    else if (pattern == "random") row = Rng.Next(6);
                    try
                    {
                        var result = method.Invoke(board, new object[] { Enum.ToObject(zombieType, type), row, 0 });
                        if (result != null) done++;
                    }
                    catch (Exception ex)
                    {
                        last = OneLine((ex.InnerException ?? ex).Message);
                    }
                }
                _message = "自定义出怪：成功生成 " + done + " / " + count + " 只";
                if (done < count && last.Length > 0) _error = "部分僵尸生成失败：" + last;
                return;
            }
            if (action == "clear_zombies")
            {
                try
                {
                    var method = FindMethod(board.GetType(), "RemoveAllZombies", 0);
                    if (method == null) { _error = "未找到清场方法"; return; }
                    method.Invoke(board, null);
                    _message = "已清除场上全部僵尸";
                }
                catch (Exception ex) { _error = "清除失败：" + OneLine((ex.InnerException ?? ex).Message); }
                return;
            }
            if (action == "save_lineup")
            {
                try
                {
                    object liveApp = _globalAppField == null ? null : _globalAppField.GetValue(null);
                    object info = GetF(liveApp, "_playerInfo");
                    Array groups = info == null ? null : GetF(info, "mCardGroup") as Array;
                    object group0 = groups == null || groups.Length == 0 ? null : groups.GetValue(0);
                    Array cards = group0 == null ? null : GetF(group0, "mCardInfo") as Array;
                    object bank = GetF(board, "mSeedBank");
                    Array packets = bank == null ? null : GetF(bank, "mSeedPackets") as Array;
                    var seedType = FindGameType("Lawn.SeedType");
                    if (info == null || cards == null || packets == null || seedType == null)
                    {
                        _error = "当前游戏版本没有可用的卡组/玩家存档字段，无法保存阵容。";
                        return;
                    }
                    var conveyor = FindMethod(board.GetType(), "HasConveyorBeltSeedBank", 0);
                    object conveyorResult = conveyor == null ? null : conveyor.Invoke(board, null);
                    if (conveyorResult is bool && (bool)conveyorResult)
                    {
                        _error = "传送带/特殊出卡关卡没有固定自选卡槽，不能把传送带卡牌保存为卡组。请在普通自选卡关卡使用。";
                        return;
                    }
                    int num = Math.Min(Convert.ToInt32(GetF(bank, "mNumPackets"), CultureInfo.InvariantCulture), packets.Length);
                    Type cardType = cards.GetType().GetElementType();
                    MethodInfo initDefault = FindMethod(cardType, "Init", 0);
                    MethodInfo initPair = FindMethod(cardType, "Init", 2);
                    if (initDefault == null || initPair == null) { _error = "未找到卡组 CardInfo.Init 方法。"; return; }
                    int written = 0;
                    for (int i = 0; i < cards.Length; i++)
                    {
                        object card = cards.GetValue(i);
                        if (card == null) continue;
                        object packet = i < num ? packets.GetValue(i) : null;
                        int packetType = packet == null ? -1 : Convert.ToInt32(GetF(packet, "mPacketType"), CultureInfo.InvariantCulture);
                        if (packet != null && packetType >= 0)
                        {
                            int imitate = Convert.ToInt32(GetF(packet, "mImitaterType"), CultureInfo.InvariantCulture);
                            initPair.Invoke(card, new object[] { Enum.ToObject(seedType, packetType), Enum.ToObject(seedType, imitate) });
                            written++;
                        }
                        else
                        {
                            initDefault.Invoke(card, null);
                        }
                    }
                    var save = FindMethod(liveApp.GetType(), "WriteCurrentUserConfig", 0);
                    if (save == null) { _error = "未找到游戏保存当前玩家的方法。"; return; }
                    object result = save.Invoke(liveApp, null);
                    if (result is bool && !(bool)result) { _error = "游戏返回保存失败（WriteCurrentUserConfig=false）。"; return; }
                    _message = "已保存 " + written + " 张卡牌到游戏卡组 1，游戏已写入玩家存档（保存前备份由编辑器创建）";
                }
                catch (Exception ex) { _error = "保存阵容失败：" + OneLine((ex.InnerException ?? ex).Message); }
                return;
            }
            if (action == "plant_row")
            {
                int row = Math.Max(0, Math.Min(5, Int(kv, "row", 0)));
                int seed = Int(kv, "seed", 0);
                int imitater = Int(kv, "imitater", -1);
                var created = FillRow(board, row, seed, imitater);
                if (created.Count == 0) _message = "整行种植：这一行没有可种的位置";
                else _message = "整行种植：已种下 " + created.Count + " 株";
                return;
            }
            if (action == "plant_column")
            {
                int column = Math.Max(0, Math.Min(MaxColumns - 1, Int(kv, "column", 0)));
                int seed = Int(kv, "seed", 0);
                int imitater = Int(kv, "imitater", -1);
                var created = FillColumn(board, column, seed, imitater);
                if (created.Count == 0) _message = "整列种植：这一列没有可种的位置";
                else _message = "整列种植：已种下 " + created.Count + " 株";
                return;
            }
            if (action == "set_slot")
            {
                int slot = Int(kv, "slot", -1);
                int seed = Int(kv, "seed", 0);
                int imitater = Int(kv, "imitater", -1);
                try
                {
                    object bank = GetF(board, "mSeedBank");
                    if (bank == null) { _error = "当前关卡没有可用卡槽"; return; }
                    int num = Convert.ToInt32(GetF(bank, "mNumPackets"));
                    Array packets = GetF(bank, "mSeedPackets") as Array;
                    if (packets == null || slot < 0 || slot >= num || slot >= packets.Length)
                    {
                        _error = "卡槽序号无效（当前有 " + num + " 个卡槽）";
                        return;
                    }
                    object packet = packets.GetValue(slot);
                    if (packet == null) { _error = "该卡槽为空"; return; }
                    var seedType = FindGameType("Lawn.SeedType");
                    var setter = FindMethod(packet.GetType(), "SetPacketType", 2);
                    if (seedType == null || setter == null) { _error = "未找到修改卡槽的方法"; return; }
                    setter.Invoke(packet, new object[] { Enum.ToObject(seedType, seed), Enum.ToObject(seedType, imitater < 0 ? -1 : imitater) });
                    _message = "阵容已修改：卡槽 " + (slot + 1) + " 已应用";
                }
                catch (Exception ex) { _error = "修改阵容失败：" + OneLine((ex.InnerException ?? ex).Message); }
                return;
            }
            _error = "未知动作：" + action;
        }

        private static List<object> FillRow(object board, int row, int seed, int imitater)
        {
            return FillLine(board, row, seed, imitater, true);
        }

        private static List<object> FillColumn(object board, int column, int seed, int imitater)
        {
            return FillLine(board, column, seed, imitater, false);
        }

        private static List<object> FillLine(object board, int line, int seed, int imitater, bool horizontal)
        {
            var created = new List<object>();
            try
            {
                var seedType = FindGameType("Lawn.SeedType");
                var canPlant = FindMethod(board.GetType(), "CanPlantAt", 4);
                var addPlant = FindMethod(board.GetType(), "AddPlant", 4);
                if (seedType == null || canPlant == null || addPlant == null)
                {
                    _error = "未找到游戏种植方法";
                    return created;
                }
                if (imitater < 0) imitater = -1;
                int limit = horizontal ? MaxColumns : MaxRows;
                for (int index = 0; index < limit; index++)
                {
                    int col = horizontal ? index : line;
                    int row = horizontal ? line : index;
                    try
                    {
                        object finalSeed = Enum.ToObject(seedType, seed);
                        object reason = canPlant.Invoke(board, new object[] { col, row, finalSeed, false });
                        if (Convert.ToInt32(reason, CultureInfo.InvariantCulture) != 0) continue;
                        object plant = addPlant.Invoke(board, new object[] { col, row, Enum.ToObject(seedType, seed), Enum.ToObject(seedType, imitater) });
                        if (plant != null) { created.Add(plant); KnownPlants.Add(plant); }
                    }
                    catch (Exception ex)
                    {
                        _error = horizontal
                            ? "第 " + (col + 1) + " 列种植失败：" + OneLine((ex.InnerException ?? ex).Message)
                            : "第 " + (row + 1) + " 行种植失败：" + OneLine((ex.InnerException ?? ex).Message);
                        Log(_error);
                    }
                }
            }
            catch (Exception ex)
            {
                _error = (horizontal ? "整行种植失败：" : "整列种植失败：") + OneLine((ex.InnerException ?? ex).Message);
            }
            return created;
        }

        private static void ApplyAutoRow(object board)
        {
            if (!_autoRow) { if (_autoRowWasOn) { KnownPlants.Clear(); _autoRowWasOn = false; } return; }
            var plants = GetF(board, "mPlants") as IList;
            if (plants == null) return;
            var current = new List<object>();
            for (int i = 0; i < plants.Count; i++)
            {
                object p = plants[i];
                if (p != null && !GetBool(p, "mDead")) current.Add(p);
            }
            if (!_autoRowWasOn)
            {
                KnownPlants.Clear();
                foreach (object p in current) KnownPlants.Add(p);
                _autoRowWasOn = true;
                return;
            }
            KnownPlants.RemoveWhere(p => p == null || GetBool(p, "mDead"));
            var fresh = new List<object>();
            foreach (object p in current)
            {
                if (KnownPlants.Add(p)) fresh.Add(p);
            }
            foreach (object p in fresh)
            {
                try
                {
                    int row = GetInt(p, "mRow", -1);
                    if (row < 0 || row > 5) continue;
                    int seed = Convert.ToInt32(GetF(p, "mSeedType"), CultureInfo.InvariantCulture);
                    int imitater = Convert.ToInt32(GetF(p, "mImitaterType"), CultureInfo.InvariantCulture);
                    var created = FillRow(board, row, seed, imitater);
                    if (created.Count > 0)
                    {
                        _treesPlanted += created.Count;
                        _message = "整行复制：手动种下 1 株后自动补齐 " + created.Count + " 株";
                    }
                }
                catch (Exception ex) { _error = "整行复制失败：" + OneLine((ex.InnerException ?? ex).Message); }
            }
        }

        private static void ApplyAutoLadder(object board)
        {
            try
            {
                var gridItems = GetF(board, "mGridItems") as IList;
                var plants = GetF(board, "mPlants") as IList;
                if (gridItems == null || plants == null) return;
                var ladders = new HashSet<long>();
                for (int i = 0; i < gridItems.Count; i++)
                {
                    object gi = gridItems[i];
                    if (gi == null || GetBool(gi, "mDead")) continue;
                    if (Convert.ToInt32(GetF(gi, "mGridItemType"), CultureInfo.InvariantCulture) != 3) continue;
                    ladders.Add(CoordKey(GetInt(gi, "mGridX", -1), GetInt(gi, "mGridY", -1)));
                }
                var addLadder = FindMethod(board.GetType(), "AddALadder", 2);
                if (addLadder == null) return;
                for (int i = 0; i < plants.Count; i++)
                {
                    object p = plants[i];
                    if (p == null || GetBool(p, "mDead")) continue;
                    int seed = Convert.ToInt32(GetF(p, "mSeedType"), CultureInfo.InvariantCulture);
                    if (seed != 30) continue; // SeedType.Pumpkinshell
                    int row = GetInt(p, "mRow", -1);
                    if (Array.IndexOf(LandRows, row) < 0) continue;
                    int col = GetInt(p, "mPlantCol", -1);
                    if (col < 0 || col >= MaxColumns) continue;
                    long key = CoordKey(col, row);
                    if (ladders.Contains(key)) continue;
                    try
                    {
                        addLadder.Invoke(board, new object[] { col, row });
                        ladders.Add(key); // also guards multiple pumpkin layers in the same tick
                        _treesPlanted++;
                        _message = "自动梯子：已为南瓜壳加上梯子";
                    }
                    catch (Exception ex)
                    {
                        _error = "自动梯子失败：" + OneLine((ex.InnerException ?? ex).Message);
                        Log(_error);
                    }
                }
            }
            catch (Exception ex) { Log("auto ladder: " + OneLine(ex.Message)); }
        }

        private static long CoordKey(int x, int y)
        {
            return ((long)y << 32) | (uint)x;
        }

        private static void WriteState()
        {
            var sb = new StringBuilder(512);
            sb.AppendLine("protocol=1");
            sb.AppendLine("pid=" + System.Diagnostics.Process.GetCurrentProcess().Id.ToString(CultureInfo.InvariantCulture));
            sb.AppendLine("ready=" + (_ready ? "1" : "0"));
            sb.AppendLine("board=" + (_boardReady ? "1" : "0"));
            sb.AppendLine("seq=" + _lastSeq.ToString(CultureInfo.InvariantCulture));
            sb.AppendLine("message=" + OneLine(_message));
            sb.AppendLine("error=" + OneLine(_error));
            sb.AppendLine("auto_row=" + (_autoRow ? "1" : "0"));
            sb.AppendLine("rows_filled=" + _treesPlanted.ToString(CultureInfo.InvariantCulture));
            if (_ready && _lastBoard != null)
            {
                try
                {
                    sb.AppendLine("sun=" + Convert.ToInt32(GetF(_lastBoard, "mSunMoney"), CultureInfo.InvariantCulture).ToString(CultureInfo.InvariantCulture));
                    object liveApp = _globalAppField == null ? null : _globalAppField.GetValue(null);
                    sb.AppendLine("scene=" + Convert.ToInt32(GetF(liveApp, "mGameScene") ?? 0, CultureInfo.InvariantCulture));
                }
                catch { }
                try
                {
                    var plants = GetF(_lastBoard, "mPlants") as ICollection;
                    var zombies = GetF(_lastBoard, "mZombies") as ICollection;
                    if (plants != null) sb.AppendLine("plants=" + plants.Count);
                    if (zombies != null) sb.AppendLine("zombies=" + zombies.Count);
                    object liveApp = _globalAppField == null ? null : _globalAppField.GetValue(null);
                    sb.AppendLine("easy_planting=" + (GetBool(liveApp, "mEasyPlantingCheat") ? "1" : "0"));
                    sb.AppendLine("game_mode=" + Convert.ToInt32(GetF(liveApp, "mGameMode"), CultureInfo.InvariantCulture));
                }
                catch { }
                try
                {
                    object bank = GetF(_lastBoard, "mSeedBank");
                    if (bank != null)
                    {
                        int num = Convert.ToInt32(GetF(bank, "mNumPackets"), CultureInfo.InvariantCulture);
                        Array packets = GetF(bank, "mSeedPackets") as Array;
                        if (packets != null)
                        {
                            var items = new List<string>();
                            for (int i = 0; i < num && i < packets.Length; i++)
                            {
                                object packet = packets.GetValue(i);
                                if (packet == null) continue;
                                int seed = Convert.ToInt32(GetF(packet, "mPacketType"), CultureInfo.InvariantCulture);
                                int imitater = Convert.ToInt32(GetF(packet, "mImitaterType"), CultureInfo.InvariantCulture);
                                items.Add(i + ":" + seed + ":" + imitater);
                            }
                            sb.AppendLine("packets=" + string.Join(",", items.ToArray()));
                        }
                    }
                }
                catch { }
            }
            string output = sb.ToString();
            try
            {
                string temp = _statePath + ".tmp";
                File.WriteAllText(temp, output, Utf8);
                File.Move(temp, _statePath, true);
            }
            catch
            {
                try { File.WriteAllText(_statePath, output, Utf8); } catch { }
            }
        }

        private static string OneLine(string value)
        {
            return (value ?? "").Replace("\r", " ").Replace("\n", " ").Replace("\t", " ");
        }

        private static Type FindGameType(string fullName)
        {
            Type type = Type.GetType(fullName + ", Lawn", false);
            if (type != null) return type;
            foreach (Assembly assembly in AppDomain.CurrentDomain.GetAssemblies())
            {
                if (assembly.GetName().Name != "Lawn") continue;
                type = assembly.GetType(fullName, false);
                if (type != null) return type;
            }
            return null;
        }

        private static FieldInfo Field(Type type, string name)
        {
            string key = type.FullName + "|" + name;
            FieldInfo fi;
            if (FieldCache.TryGetValue(key, out fi)) return fi;
            for (Type t = type; t != null; t = t.BaseType)
            {
                fi = t.GetField(name, All | BindingFlags.DeclaredOnly);
                if (fi != null) { FieldCache[key] = fi; return fi; }
            }
            FieldCache[key] = null;
            return null;
        }

        private static MethodInfo FindMethod(Type type, string name, int parameterCount)
        {
            string key = type.FullName + "|" + name + "|" + parameterCount;
            MethodInfo mi;
            if (MethodCache.TryGetValue(key, out mi)) return mi;
            foreach (MethodInfo candidate in type.GetMethods(All))
            {
                if (candidate.Name == name && candidate.GetParameters().Length == parameterCount)
                {
                    MethodCache[key] = candidate;
                    return candidate;
                }
            }
            MethodCache[key] = null;
            return null;
        }

        private static object GetF(object target, string name)
        {
            if (target == null) return null;
            FieldInfo fi = Field(target.GetType(), name);
            return fi == null ? null : fi.GetValue(target);
        }

        private static void SetF(object target, string name, object value)
        {
            if (target == null) return;
            FieldInfo fi = Field(target.GetType(), name);
            if (fi != null) fi.SetValue(target, value);
        }

        private static bool GetBool(object target, string name)
        {
            return GetF(target, name) is bool && (bool)GetF(target, name);
        }

        private static int GetInt(object target, string name, int fallback)
        {
            object value = GetF(target, name);
            if (value == null) return fallback;
            try { return Convert.ToInt32(value, CultureInfo.InvariantCulture); }
            catch { return fallback; }
        }
    }
}
