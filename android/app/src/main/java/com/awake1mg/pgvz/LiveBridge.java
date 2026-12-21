package com.awake1mg.pgvz;

import android.content.Context;
import android.util.Base64;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Locale;

/**
 * Loopback bridge to the debug service bundled with the installed Android game.
 *
 * The editor never attaches ptrace and needs no root. It sends IronPython
 * commands to the game's own 127.0.0.1:8080/Py endpoint. res/raw/live_agent.py
 * is evaluated in that process and installs a small MonoMod detour on
 * Lawn.Board.Update so every gameplay mutation runs on the game's real update
 * thread. The WebSocket thread only enqueues commands and reads snapshots.
 */
final class LiveBridge {
    static final int PORT = 8080;
    static final String GAME_PACKAGE = "net.pvz.pgvz.zbcteam";
    static final String GAME_ACTIVITY = "crc647b82bd403ffb43a4.PvZActivity";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static volatile String bootScript = "";

    private LiveBridge() { }

    static void init(Context context) {
        if (bootScript.length() > 0) return;
        try (InputStream in = context.getResources().openRawResource(R.raw.live_agent)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) >= 0) out.write(buf, 0, n);
            bootScript = new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            bootScript = "";
        }
    }

    static final class Result {
        final boolean ok;
        final String text;
        Result(boolean ok, String text) { this.ok = ok; this.text = text == null ? "" : text; }
    }

    static final class Snapshot {
        boolean available;
        String scene = "";
        boolean board;
        long sun;
        int plants;
        int zombies;
        long coins;
        final boolean[] flags = new boolean[4];
        final int[] packetSeed = new int[10];
        final int[] packetImitater = new int[10];
        String error = "";
        Snapshot() { Arrays.fill(packetSeed, -1); Arrays.fill(packetImitater, -1); }
    }

    /** Run a wrapped agent command and return its final expression's repr. */
    private static Result evaluate(String script, int timeoutMs) {
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress("127.0.0.1", PORT), Math.min(1200, timeoutMs));
            socket.setSoTimeout(timeoutMs);
            OutputStream out = socket.getOutputStream();
            DataInputStream in = new DataInputStream(socket.getInputStream());
            byte[] nonce = new byte[16];
            RANDOM.nextBytes(nonce);
            String key = Base64.encodeToString(nonce, Base64.NO_WRAP);
            String request = "GET /Py HTTP/1.1\r\nHost: 127.0.0.1:" + PORT + "\r\n"
                + "Upgrade: websocket\r\nConnection: Upgrade\r\n"
                + "Sec-WebSocket-Key: " + key + "\r\nSec-WebSocket-Version: 13\r\n\r\n";
            out.write(request.getBytes(StandardCharsets.US_ASCII));
            out.flush();
            String headers = readHeaders(in);
            if (!headers.startsWith("HTTP/1.1 101")) return new Result(false, "游戏调试通道未接受 WebSocket 连接");
            writeFrame(out, 0x1, script.getBytes(StandardCharsets.UTF_8));
            while (true) {
                int first = in.read();
                if (first < 0) return new Result(false, "游戏调试通道已关闭");
                int second = in.readUnsignedByte();
                boolean fin = (first & 0x80) != 0;
                int opcode = first & 0x0F;
                boolean masked = (second & 0x80) != 0;
                long length = second & 0x7F;
                if (length == 126) length = in.readUnsignedShort();
                else if (length == 127) length = in.readLong();
                if (length < 0 || length > 8 * 1024 * 1024) throw new IOException("WebSocket frame too large");
                byte[] mask = null;
                if (masked) { mask = new byte[4]; in.readFully(mask); }
                byte[] payload = new byte[(int) length];
                in.readFully(payload);
                if (masked) for (int i = 0; i < payload.length; i++) payload[i] ^= mask[i & 3];
                if (opcode == 0x9) { writeFrame(out, 0xA, payload); continue; }
                if (opcode == 0x8) return new Result(false, "游戏调试通道已断开");
                if (opcode != 0x1 || !fin) continue;
                String text = new String(payload, StandardCharsets.UTF_8);
                if (text.trim().isEmpty()) continue;
                JSONObject obj;
                try { obj = new JSONObject(text); } catch (Exception ignored) { continue; }
                if (!"execution".equals(obj.optString("eventtype"))) continue;
                int status = obj.optInt("statuscode", 1);
                Object result = obj.opt("result");
                String message = result == null || result == JSONObject.NULL ? "" : String.valueOf(result);
                if (status == -1) {
                    String errorType = obj.optString("errortype", "");
                    return new Result(false, message.isEmpty() ? errorType : message);
                }
                if (message.length() >= 2) {
                    char qFirst = message.charAt(0), qLast = message.charAt(message.length() - 1);
                    if ((qFirst == '\'' && qLast == '\'') || (qFirst == '"' && qLast == '"')) {
                        message = message.substring(1, message.length() - 1);
                    }
                }
                return new Result(true, message);
            }
        } catch (ConnectException ex) {
            return new Result(false, "未检测到游戏内调试服务（127.0.0.1:" + PORT + "）");
        } catch (SocketTimeoutException ex) {
            return new Result(false, "游戏调试服务响应超时");
        } catch (Exception ex) {
            String msg = ex.getMessage();
            return new Result(false, msg == null || msg.isEmpty() ? ex.getClass().getSimpleName() : msg);
        } finally {
            try { socket.close(); } catch (IOException ignored) { }
        }
    }

    private static Result runAgent(String command, int timeoutMs) {
        String boot = bootScript;
        if (boot.isEmpty()) return new Result(false, "实时脚本资源缺失");
        return evaluate(boot + "\n" + command + "\n", timeoutMs);
    }

    private static String readHeaders(InputStream input) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int state = 0;
        while (out.size() < 16384) {
            int b = input.read();
            if (b < 0) break;
            out.write(b);
            if ((state == 0 || state == 2) && b == '\r') state++;
            else if ((state == 1 || state == 3) && b == '\n') state++;
            else state = (b == '\r') ? 1 : 0;
            if (state == 4) break;
        }
        return new String(out.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    private static void writeFrame(OutputStream out, int opcode, byte[] payload) throws IOException {
        out.write(0x80 | opcode);
        int length = payload.length;
        if (length <= 125) {
            out.write(0x80 | length);
        } else if (length <= 65535) {
            out.write(0x80 | 126);
            out.write((length >>> 8) & 0xFF);
            out.write(length & 0xFF);
        } else {
            out.write(0x80 | 127);
            for (int i = 7; i >= 0; i--) out.write((int) (((long) length >>> (8 * i)) & 0xFF));
        }
        byte[] mask = new byte[4];
        RANDOM.nextBytes(mask);
        out.write(mask);
        byte[] masked = new byte[length];
        for (int i = 0; i < length; i++) masked[i] = (byte) (payload[i] ^ mask[i & 3]);
        out.write(masked);
        out.flush();
    }

    private static String q(String value) { return "'" + value.replace("\\", "\\\\").replace("'", "\\'") + "'"; }
    private static String pyBool(boolean value) { return value ? "True" : "False"; }

    private static Result action(String name, String pythonArgs, int timeoutMs) {
        return runAgent("_pgvz_call(" + q(name) + ", " + pythonArgs + ", " + Math.max(2.0, timeoutMs / 1000.0 - 0.6) + ")", timeoutMs);
    }

    static Snapshot snapshot(int timeoutMs) {
        Snapshot snap = new Snapshot();
        Result result = runAgent("_pgvz_status()", timeoutMs);
        if (!result.ok) { snap.error = result.text; return snap; }
        if (result.text.startsWith("ok=0|error=")) { snap.error = result.text.substring(11); return snap; }
        snap.available = true;
        for (String part : result.text.split("\\|")) {
            int eq = part.indexOf('=');
            if (eq < 0) continue;
            String key = part.substring(0, eq).trim(), value = part.substring(eq + 1).trim();
            try {
                if ("scene".equals(key)) snap.scene = value;
                else if ("board".equals(key)) snap.board = "1".equals(value);
                else if ("sun".equals(key)) snap.sun = Long.parseLong(value);
                else if ("plants".equals(key)) snap.plants = Integer.parseInt(value);
                else if ("zombies".equals(key)) snap.zombies = Integer.parseInt(value);
                else if ("coins".equals(key)) snap.coins = Long.parseLong(value);
                else if ("flags".equals(key)) {
                    String[] fs = value.split(",");
                    for (int i = 0; i < fs.length && i < 4; i++) snap.flags[i] = "1".equals(fs[i]);
                } else if ("packets".equals(key) && !value.isEmpty()) {
                    for (String entry : value.split(",")) {
                        String[] p = entry.split(":");
                        if (p.length != 3) continue;
                        int index = Integer.parseInt(p[0]), seed = Integer.parseInt(p[1]), imitate = Integer.parseInt(p[2]);
                        if (index >= 0 && index < 10) { snap.packetSeed[index] = seed; snap.packetImitater[index] = imitate; }
                    }
                }
            } catch (NumberFormatException ignored) { }
        }
        return snap;
    }

    static Result setToggles(boolean purple, boolean infiniteSun, boolean autoLadder, boolean autoRow) {
        String args = "{'purple':" + pyBool(purple) + ",'infinite_sun':" + pyBool(infiniteSun) + ",'auto_ladder':" + pyBool(autoLadder) + ",'auto_row':" + pyBool(autoRow) + "}";
        return action("set_toggles", args, 3000);
    }

    static Result setSeedSlot(int slot, int seed, int imitater) {
        return action("set_slot", String.format(Locale.US, "{'slot':%d,'seed':%d,'imitater':%d}", slot, seed, imitater), 3500);
    }

    static Result plantRow(int row, int seed, int imitater) {
        return action("plant_row", String.format(Locale.US, "{'row':%d,'seed':%d,'imitater':%d}", row, seed, imitater), 4000);
    }

    static Result plantColumn(int column, int seed, int imitater) {
        return action("plant_column", String.format(Locale.US, "{'column':%d,'seed':%d,'imitater':%d}", column, seed, imitater), 4000);
    }

    static Result spawnZombies(int zombieType, int count, String pattern, int row) {
        return action("spawn", String.format(Locale.US, "{'zombie_type':%d,'count':%d,'pattern':%s,'row':%d}", zombieType, count, q(pattern), row), 5000);
    }

    static Result clearZombies() { return action("clear_zombies", "{}", 4000); }

    static Result saveLineup() { return action("save_lineup", "{}", 6000); }

    /** Floating-window quick actions and legacy helpers. */
    static Result injectSun(int amount) {
        return action("set_sun", "{'amount':" + amount + "}", 3000);
    }

    static Result setAllSeedPackets(int seed) {
        return action("fill_lineup", "{'seed':" + seed + "}", 4000);
    }

    // Kept package-private for the optional floating quick panel.
    static final String[] PLANT_NAMES = {
        "豌豆射手", "向日葵", "樱桃炸弹", "坚果墙", "土豆雷", "寒冰射手", "大嘴花", "双发射手",
        "小喷菇", "阳光菇", "大喷菇", "墓碑吞噬者", "魅惑菇", "胆小菇", "寒冰菇", "毁灭菇",
        "睡莲", "窝瓜", "三线射手", "缠绕水草", "火爆辣椒", "地刺", "火炬树桩", "高坚果",
        "海蘑菇", "路灯花", "仙人掌", "三叶草", "裂荚射手", "杨桃", "南瓜壳", "磁力菇",
        "卷心菜投手", "花盆", "玉米投手", "咖啡豆", "大蒜", "叶子保护伞", "金盏花", "西瓜投手",
        "加特林豌豆", "双子向日葵", "忧郁菇", "猫尾草", "冰西瓜", "吸金磁", "地刺王", "玉米加农炮",
        "超级大嘴花", "腌辣椒", "火焰菇", "龙舌兰", "终焰花", "模仿者", "爆炸坚果", "巨型坚果",
        "幼苗", "左向射手", "随机模仿者", "随机模仿僵尸", "催眠猫尾草", "向日葵豌豆", "豌豆坚果",
        "向日葵坚果", "冰坚果",
    };

    static final String[] ZOMBIE_NAMES = {
        "普通僵尸", "旗帜僵尸", "路障僵尸", "撑杆僵尸", "铁桶僵尸", "读报僵尸", "铁栅门僵尸", "橄榄球僵尸",
        "舞王僵尸", "伴舞僵尸", "鸭子救生圈僵尸", "潜水僵尸", "冰车僵尸", "雪橇车僵尸", "海豚骑士僵尸", "玩偶匣僵尸",
        "气球僵尸", "矿工僵尸", "跳跳僵尸", "雪人僵尸", "蹦极僵尸", "扶梯僵尸", "投石车僵尸", "巨人僵尸",
        "小鬼僵尸", "僵王博士", "豌豆头僵尸", "坚果头僵尸", "辣椒头僵尸", "加特林头僵尸", "窝瓜头僵尸", "高坚果头僵尸",
        "红眼巨人僵尸", "机械巨人", "红眼机械巨人", "武僧僵尸", "橄榄球精英僵尸", "忍者僵尸", "符咒僵尸", "直升机僵尸",
    };

    static String plantName(int id) { return id >= 0 && id < PLANT_NAMES.length ? PLANT_NAMES[id] : ("未知卡牌 #" + id); }
    static String plantName(String numeric) {
        try { return plantName(Integer.parseInt(numeric.trim())); } catch (Exception ex) { return "未知卡牌 #" + numeric; }
    }
}
