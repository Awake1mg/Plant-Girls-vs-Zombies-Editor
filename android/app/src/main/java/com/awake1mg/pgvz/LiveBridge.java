package com.awake1mg.pgvz;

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
import java.util.ArrayList;
import java.util.List;

/**
 * Experimental bridge to the debug service bundled with the Android game build.
 *
 * The game starts its own IronPython interactive WebSocket endpoint on the
 * loopback interface (port 8080, path /Py). Sending a script there executes it
 * inside the running game process, which lets us change live LawnApp/Board
 * fields without root or ptrace. Nothing is written to game files and the
 * experimental live page simply reports that the endpoint is unavailable on
 * builds that do not include it.
 */
final class LiveBridge {
    static final int PORT = 8080;
    private static final SecureRandom RANDOM = new SecureRandom();

    static final class Result {
        final boolean ok;
        final String text;

        Result(boolean ok, String text) {
            this.ok = ok;
            this.text = text == null ? "" : text;
        }
    }

    static final class Snapshot {
        boolean available;
        String scene = "";
        boolean board;
        long sun;
        int plants;
        int zombies;
        long coins;
        final List<String> packets = new ArrayList<String>();
        String error = "";
    }

    private LiveBridge() {
    }

    /** Run a script in the game process and return the final expression's repr string. */
    static Result evaluate(String script, int timeoutMs) {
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
            if (!headers.startsWith("HTTP/1.1 101")) {
                return new Result(false, "游戏调试通道未接受 WebSocket 连接");
            }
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
                if (length < 0 || length > 4 * 1024 * 1024) throw new IOException("WebSocket frame too large");
                byte[] mask = null;
                if (masked) {
                    mask = new byte[4];
                    in.readFully(mask);
                }
                byte[] payload = new byte[(int) length];
                in.readFully(payload);
                if (masked) for (int i = 0; i < payload.length; i++) payload[i] ^= mask[i & 3];
                if (opcode == 0x9) {
                    writeFrame(out, 0xA, payload);
                    continue;
                }
                if (opcode == 0x8) return new Result(false, "游戏调试通道已断开");
                if (opcode != 0x1 || !fin) continue;
                String text = new String(payload, StandardCharsets.UTF_8);
                if (text.trim().isEmpty()) continue;
                JSONObject obj;
                try {
                    obj = new JSONObject(text);
                } catch (Exception ignored) {
                    continue;
                }
                if (!"execution".equals(obj.optString("eventtype"))) continue;
                int status = obj.optInt("statuscode", 1);
                Object result = obj.opt("result");
                String message = result == null || result == JSONObject.NULL ? "" : String.valueOf(result);
                if (status == -1) {
                    String errorType = obj.optString("errortype", "");
                    return new Result(false, message.isEmpty() ? errorType : message);
                }
                // The game sends repr(result): ordinary strings arrive wrapped in quotes.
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

    // ------------------------------------------------------------------
    // Scripts executed inside the running game process (IronPython 3.4).
    // They touch live objects only; no file or save data is written.
    // ------------------------------------------------------------------
    private static final String STATUS_SCRIPT =
        "import clr, Sexy, Lawn\n" +
        "app=Sexy.GlobalStaticVars.gLawnApp\n" +
        "info=app.mPlayerInfo\n" +
        "b=app.mBoard\n" +
        "if b is None:\n" +
        "    result='scene=%s|board=0|sun=0|plants=0|zombies=0|coins=%s|packets=' % (app.mGameScene, info.mCoins)\n" +
        "else:\n" +
        "    bank=b.mSeedBank\n" +
        "    if bank is None:\n" +
        "        packetstr=''\n" +
        "    else:\n" +
        "        packetstr=','.join([str(int(bank.mSeedPackets[i].mPacketType)) for i in range(bank.mNumPackets)])\n" +
        "    result='scene=%s|board=1|sun=%s|plants=%s|zombies=%s|coins=%s|packets=%s' % (app.mGameScene, b.mSunMoney, len(b.mPlants), len(b.mZombies), info.mCoins, packetstr)\n" +
        "result\n";

    private static final String SUN_SCRIPT =
        "import clr, Sexy, Lawn\n" +
        "b=Sexy.GlobalStaticVars.gLawnApp.mBoard\n" +
        "if b is None: raise Exception('NO_BOARD')\n" +
        "b.mSunMoney=%d\n" +
        "str(b.mSunMoney)\n";

    private static String packetScript(int slot, int seedId) {
        return "import clr, Sexy, Lawn, System\n" +
            "b=Sexy.GlobalStaticVars.gLawnApp.mBoard\n" +
            "if b is None: raise Exception('NO_BOARD')\n" +
            "bank=b.mSeedBank\n" +
            "if bank is None: raise Exception('NO_BANK')\n" +
            "idx=" + slot + "\n" +
            "if idx < 0 or idx >= bank.mNumPackets: raise Exception('SLOT_EMPTY')\n" +
            "p=bank.mSeedPackets[idx]\n" +
            "if p is None: raise Exception('SLOT_EMPTY')\n" +
            "p.mPacketType=System.Enum.ToObject(Lawn.SeedType, " + seedId + ")\n" +
            "p.mActive=True\n" +
            "p.mRefreshing=False\n" +
            "p.mRefreshCounter=0\n" +
            "p.mRefreshTime=0\n" +
            "str(p.mPacketType)\n";
    }

    private static String allPacketsScript(int seedId) {
        return "import clr, Sexy, Lawn, System\n" +
            "b=Sexy.GlobalStaticVars.gLawnApp.mBoard\n" +
            "if b is None: raise Exception('NO_BOARD')\n" +
            "bank=b.mSeedBank\n" +
            "if bank is None: raise Exception('NO_BANK')\n" +
            "if bank.mNumPackets < 1: raise Exception('SLOT_EMPTY')\n" +
            "for i in range(bank.mNumPackets):\n" +
            "    p=bank.mSeedPackets[i]\n" +
            "    p.mPacketType=System.Enum.ToObject(Lawn.SeedType, " + seedId + ")\n" +
            "    p.mActive=True\n" +
            "    p.mRefreshing=False\n" +
            "    p.mRefreshCounter=0\n" +
            "    p.mRefreshTime=0\n" +
            "str(bank.mNumPackets)\n";
    }

    static Snapshot snapshot(int timeoutMs) {
        Snapshot snap = new Snapshot();
        Result result = evaluate(STATUS_SCRIPT, timeoutMs);
        if (!result.ok) {
            snap.error = result.text;
            return snap;
        }
        snap.available = true;
        for (String part : result.text.split("\\|")) {
            int eq = part.indexOf('=');
            if (eq < 0) continue;
            String key = part.substring(0, eq).trim();
            String value = part.substring(eq + 1).trim();
            try {
                if ("scene".equals(key)) snap.scene = value;
                else if ("board".equals(key)) snap.board = "1".equals(value);
                else if ("sun".equals(key)) snap.sun = Long.parseLong(value);
                else if ("plants".equals(key)) snap.plants = Integer.parseInt(value);
                else if ("zombies".equals(key)) snap.zombies = Integer.parseInt(value);
                else if ("coins".equals(key)) snap.coins = Long.parseLong(value);
                else if ("packets".equals(key) && !value.isEmpty()) {
                    for (String p : value.split(",")) if (!p.isEmpty()) snap.packets.add(p);
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return snap;
    }

    static Result injectSun(int amount) {
        return evaluate(String.format(java.util.Locale.US, SUN_SCRIPT, amount), 2500);
    }

    static Result setSeedPacket(int slot, int seedId) {
        return evaluate(packetScript(slot, seedId), 2500);
    }

    static Result setAllSeedPackets(int seedId) {
        return evaluate(allPacketsScript(seedId), 2500);
    }

    /** Chinese display names in the same SeedType numeric order used by the live enum. */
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

    static String plantName(String enumName) {
        if (enumName == null) return "—";
        try {
            int id = Integer.parseInt(enumName.trim());
            if (id >= 0 && id < PLANT_NAMES.length) return PLANT_NAMES[id];
        } catch (NumberFormatException ignored) {
        }
        return enumName;
    }
}
