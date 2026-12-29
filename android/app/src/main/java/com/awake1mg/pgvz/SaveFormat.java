package com.awake1mg.pgvz;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Offline reader / safe patcher for Plant Girls vs Zombies user*.dat profiles.
 *
 * This is a dependency-free Java port of the Windows editor's save_format.py.
 * It accepts the old and new profile layouts, validates every structural field
 * (including the trailing 777 check), and only writes the fields exposed for
 * editing. Array data, mail, garden pots and all other bytes are preserved.
 */
public final class SaveFormat {
    public static final int PROFILE_MAGIC = 99_816_666;
    public static final int BOARD_MAGIC = 14_372_508;
    public static final int SAVE_TYPE_MAGIC = 20_208_888;
    public static final int FINAL_CHECK = 777;
    public static final int LIST_COUNT_MAGIC = 1_437_666;
    public static final int[] SUPPORTED_VERSIONS = {16, 21};

    private static final String[] ENUM_TABLES_OLD = {
        "SeedType", "GardenType", "FacingDirection", "DrawVariation",
        "PottedPlantAge", "PottedPlantNeed", "TouchRewards",
    };
    private static final String[] ENUM_TABLES_NEW = {
        "SeedType", "GardenType", "FacingDirection", "DrawVariation",
        "PottedPlantAge", "PottedPlantNeed", "TouchRewards", "CoinType", "MailType",
    };

    public static final class SaveFormatException extends Exception {
        public SaveFormatException(String message) {
            super(message);
        }
    }

    public static final class Field {
        public final String name;
        public final String kind;
        public final int offset;
        public final int size;
        public final Object value;
        public final boolean editable;

        Field(String name, String kind, int offset, int size, Object value, boolean editable) {
            this.name = name;
            this.kind = kind;
            this.offset = offset;
            this.size = size;
            this.value = value;
            this.editable = editable;
        }
    }

    public static final class ProfileSave {
        public final byte[] raw;
        public final int version;
        public final Map<String, Field> fields;
        public final Map<String, Integer> arrayOffsets;
        public final boolean[] plantTypesUsed;
        public final boolean[] shownAchievements;
        public final boolean[] earnedAchievements;
        public final int pottedCapacity;
        public final int pottedSlotsUsed;
        public final int recordCount;
        public final int mailCount;
        public final String appVersion;
        public final String highestAppVersion;

        ProfileSave(byte[] raw, int version, Map<String, Field> fields,
                    Map<String, Integer> arrayOffsets, boolean[] plantTypesUsed,
                    boolean[] shownAchievements, boolean[] earnedAchievements,
                    int pottedCapacity, int pottedSlotsUsed, int recordCount,
                    int mailCount, String appVersion, String highestAppVersion) {
            this.raw = raw;
            this.version = version;
            this.fields = fields;
            this.arrayOffsets = arrayOffsets;
            this.plantTypesUsed = plantTypesUsed;
            this.shownAchievements = shownAchievements;
            this.earnedAchievements = earnedAchievements;
            this.pottedCapacity = pottedCapacity;
            this.pottedSlotsUsed = pottedSlotsUsed;
            this.recordCount = recordCount;
            this.mailCount = mailCount;
            this.appVersion = appVersion;
            this.highestAppVersion = highestAppVersion;
        }

        public String name() {
            return (String) fields.get("mName").value;
        }

        public long getLong(String name) {
            Field f = fields.get(name);
            if (f == null) throw new IllegalArgumentException("missing field " + name);
            if (f.value instanceof Boolean) return ((Boolean) f.value) ? 1L : 0L;
            return ((Number) f.value).longValue();
        }

        public boolean getBool(String name) {
            Field f = fields.get(name);
            if (f == null) throw new IllegalArgumentException("missing field " + name);
            return (Boolean) f.value;
        }

        public String getString(String name) {
            Field f = fields.get(name);
            return f == null || f.value == null ? null : String.valueOf(f.value);
        }
    }

    public static final Set<String> EDITABLE_FIELDS = new HashSet<String>(Arrays.asList(
        "mName", "mCoins", "mLevel", "mFinishedAdventure", "mZombiesKilled",
        "mMoneySpent", "mHasUnlockedMinigames", "mHasUnlockedPuzzleMode",
        "mHasUnlockedSurvivalMode", "mAdventureModeHard", "mClassicSeedChooser",
        "mCoinAutoCollect", "mPlayTimeActivePlayer", "mPlayTimeInactivePlayer",
        "mMiniGamesUnlocked", "mMiniGamesUnlockable",
        "mVasebreakerUnlocked", "mIZombieUnlocked", "mPlantTypesUsed"
    ));

    public static final Map<String, long[]> NUMERIC_RANGES = new HashMap<String, long[]>();

    static {
        NUMERIC_RANGES.put("mCoins", new long[]{0L, 999_999L});
        NUMERIC_RANGES.put("mLevel", new long[]{1L, 50L});
        NUMERIC_RANGES.put("mFinishedAdventure", new long[]{0L, 1_000_000L});
        NUMERIC_RANGES.put("mZombiesKilled", new long[]{0L, Long.MAX_VALUE});
        NUMERIC_RANGES.put("mMoneySpent", new long[]{0L, 2_147_483_647L});
        NUMERIC_RANGES.put("mPlayTimeActivePlayer", new long[]{0L, 2_147_483_647L});
        NUMERIC_RANGES.put("mPlayTimeInactivePlayer", new long[]{0L, 2_147_483_647L});
        NUMERIC_RANGES.put("mMiniGamesUnlocked", new long[]{0L, 20L});
        NUMERIC_RANGES.put("mMiniGamesUnlockable", new long[]{0L, 20L});
        NUMERIC_RANGES.put("mVasebreakerUnlocked", new long[]{0L, 10L});
        NUMERIC_RANGES.put("mIZombieUnlocked", new long[]{0L, 10L});
    }

    private SaveFormat() {
    }

    private static final class Reader {
        final byte[] data;
        int pos;

        Reader(byte[] data, int pos) {
            this.data = data;
            this.pos = pos;
        }

        private void need(int size) throws SaveFormatException {
            if (size < 0 || pos + size > data.length) {
                throw new SaveFormatException(String.format(
                    "存档在偏移 0x%X 处提前结束（还需要 %d 字节）", pos, size));
            }
        }

        int u8() throws SaveFormatException {
            need(1);
            return data[pos++] & 0xFF;
        }

        int i32() throws SaveFormatException {
            need(4);
            int v = (data[pos] & 0xFF)
                | ((data[pos + 1] & 0xFF) << 8)
                | ((data[pos + 2] & 0xFF) << 16)
                | ((data[pos + 3] & 0xFF) << 24);
            pos += 4;
            return v;
        }

        long u32() throws SaveFormatException {
            return ((long) i32()) & 0xFFFFFFFFL;
        }

        long i64() throws SaveFormatException {
            need(8);
            long v = 0;
            for (int i = 7; i >= 0; i--) v = (v << 8) | (data[pos + i] & 0xFFL);
            pos += 8;
            return v;
        }

        double f64() throws SaveFormatException {
            return Double.longBitsToDouble(i64());
        }

        boolean boolByte(String what) throws SaveFormatException {
            int v = u8();
            if (v != 0 && v != 1) {
                throw new SaveFormatException(String.format(
                    "%s 的布尔值非法：0x%02X（偏移 0x%X）", what, v, pos - 1));
            }
            return v == 1;
        }

        String string16(String what) throws SaveFormatException {
            int start = pos;
            int size = i32();
            if (size == -1) return null;
            if (size < 0 || (size & 1) != 0) {
                throw new SaveFormatException(String.format(
                    "%s 的 UTF-16 长度非法：%d（偏移 0x%X）", what, size, start));
            }
            need(size);
            byte[] raw = Arrays.copyOfRange(data, pos, pos + size);
            pos += size;
            CharsetDecoder decoder = StandardCharsets.UTF_16LE.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
            try {
                return decoder.decode(ByteBuffer.wrap(raw)).toString();
            } catch (CharacterCodingException ex) {
                throw new SaveFormatException(String.format(
                    "%s 的 UTF-16 文本损坏（偏移 0x%X）", what, start));
            }
        }
    }

    private static final class Builder {
        final Reader r;
        final Map<String, Field> fields = new HashMap<String, Field>();

        Builder(Reader r) {
            this.r = r;
        }

        Object scalar(String name, String kind) throws SaveFormatException {
            int offset = r.pos;
            Object value;
            int size;
            if ("i32".equals(kind)) {
                value = Long.valueOf(r.i32());
                size = 4;
            } else if ("u32".equals(kind)) {
                value = Long.valueOf(r.u32());
                size = 4;
            } else if ("i64".equals(kind)) {
                value = Long.valueOf(r.i64());
                size = 8;
            } else {
                value = Double.valueOf(r.f64());
                size = 8;
            }
            fields.put(name, new Field(name, kind, offset, size, value, EDITABLE_FIELDS.contains(name)));
            return value;
        }

        boolean bool(String name) throws SaveFormatException {
            int offset = r.pos;
            boolean value = r.boolByte(name);
            fields.put(name, new Field(name, "bool", offset, 1, Boolean.valueOf(value), EDITABLE_FIELDS.contains(name)));
            return value;
        }
    }

    /** Parse and fully validate an old/new userN.dat player profile. */
    public static ProfileSave parse(byte[] raw) throws SaveFormatException {
        if (raw == null) throw new SaveFormatException("没有存档数据。");
        final byte[] data = raw;
        if (data.length < 12) throw new SaveFormatException("文件太短，不是玩家存档。");
        Reader r = new Reader(data, 0);
        long magic = r.u32();
        long versionLong = r.u32();
        long typeMagic = r.u32();
        if (magic == BOARD_MAGIC) {
            throw new SaveFormatException("这是进行中的关卡存档（game*.dat），不是玩家档案；本工具不修改关卡棋盘。");
        }
        if (magic != PROFILE_MAGIC) {
            throw new SaveFormatException(String.format(
                "文件头不是玩家存档魔数（实际 0x%08X）。", magic));
        }
        int version = (int) versionLong;
        if (version != 16 && version != 21) {
            throw new SaveFormatException("仅支持旧版或新版玩家存档；此文件的结构版本为 " + version + "。");
        }
        if (typeMagic != SAVE_TYPE_MAGIC) {
            throw new SaveFormatException(String.format(
                "存档类型魔数不匹配：0x%08X。", typeMagic));
        }

        String[] enums = version == 16 ? ENUM_TABLES_OLD : ENUM_TABLES_NEW;
        int seedTypeCount = 0;
        for (int table = 0; table < enums.length; table++) {
            int start = r.pos;
            int count = r.i32();
            if (count < 0 || count > 4096) {
                throw new SaveFormatException(String.format(
                    "枚举名称表 %s 数量异常：%d（偏移 0x%X）", enums[table], count, start));
            }
            if (table == 0) seedTypeCount = count;
            for (int i = 0; i < count; i++) r.string16("枚举名称表 " + enums[table]);
        }

        Builder b = new Builder(r);
        Map<String, Field> fields = b.fields;
        Map<String, Integer> arrayOffsets = new HashMap<String, Integer>();

        // Player name (UTF-16LE with a byte-length prefix)
        int nameOffset = r.pos;
        String name = r.string16("玩家名 mName");
        if (name == null) throw new SaveFormatException("玩家名不能为空指针。");
        fields.put("mName", new Field("mName", "string", nameOffset, r.pos - nameOffset, name, true));

        b.scalar("mUseSeq", "u32");
        b.scalar("mId", "u32");
        b.scalar("mLevel", "i32");
        b.scalar("mCoins", "i32");
        b.scalar("mFinishedAdventure", "i32");
        for (int i = 0; i < 200; i++) r.i32(); // mChallengeRecords
        for (int i = 0; i < 80; i++) r.i32();  // mPurchases
        b.scalar("mPlayTimeActivePlayer", "i32");
        b.scalar("mPlayTimeInactivePlayer", "i32");
        b.bool("mHasUsedCheatKeys");
        b.bool("mHasWokenStinky");
        b.scalar("mDidntPurchasePacketUpgrade", "i32");
        b.scalar("mLastStinkyChocolateTime", "i64");
        b.scalar("mStinkyPosX", "i32");
        b.scalar("mStinkyPosY", "i32");
        for (String flag : new String[]{
            "mHasUnlockedMinigames", "mHasUnlockedPuzzleMode", "mHasNewMiniGame",
            "mHasNewVasebreaker", "mHasNewIZombie", "mHasNewSurvival",
            "mHasUnlockedSurvivalMode", "mNeedsMessageOnGameSelector",
            "mNeedsMagicTacoReward", "mNeedsMagicBaconReward", "mNeedsTrialLevelReset",
            "mHasSeenStinky", "mHasSeenUpsell",
        }) {
            b.bool(flag);
        }
        b.scalar("mPlaceHolderPlayerStats", "i32");
        long numPottedLong = r.i32();
        if (numPottedLong < 0 || numPottedLong > 200) {
            throw new SaveFormatException("盆栽容量异常：" + numPottedLong);
        }
        fields.put("mNumPottedPlants", new Field("mNumPottedPlants", "i32", r.pos - 4, 4, numPottedLong, false));
        int pottedUsed = 0;
        for (int index = 0; index < 200; index++) {
            boolean present = r.boolByte("盆栽槽 " + index + " 的占用标记");
            if (present) {
                pottedUsed++;
                r.i32(); r.i32(); r.i32(); r.i32(); r.i32();
                r.i64(); // watered
                r.i32(); r.i32(); r.i32(); r.i32(); r.i32();
                r.i64(); r.i64(); r.i64();
                r.i32();
            }
        }
        boolean[] shown = new boolean[18];
        arrayOffsets.put("mShownAchievements", r.pos);
        for (int i = 0; i < 18; i++) shown[i] = r.boolByte("mShownAchievements[" + i + "]");
        boolean[] earned = new boolean[18];
        arrayOffsets.put("mEarnedAchievements", r.pos);
        for (int i = 0; i < 18; i++) earned[i] = r.boolByte("mEarnedAchievements[" + i + "]");

        b.bool("mDoVibration");
        b.bool("mRunWhileLocked");
        b.bool("m500pMode");
        b.bool("mShowName");
        b.bool("mAdventureModeHard");
        if (version >= 18) b.bool("mClassicSeedChooser");
        b.scalar("mLastSeenMoreGames", "i64");
        b.bool("mNeedsGrayedPlantWarning");
        arrayOffsets.put("mPlantTypesUsed", r.pos);
        boolean[] plants = new boolean[49];
        for (int i = 0; i < 49; i++) plants[i] = r.boolByte("mPlantTypesUsed[" + i + "]");
        b.bool("mZenGardenTutorialComplete");
        b.bool("mIsDaveTalkingZenTutorial");
        b.bool("mIsInZenTutorial");
        b.scalar("mZenTutorialMessage", "i32");
        b.bool("mHasFinishedTutorial");
        b.scalar("mZombiesKilled", "i64");
        b.scalar("mVasebreakerScore", "i64");
        b.scalar("mIZombieScore", "i64");
        b.scalar("mMiniGamesUnlocked", "i32");
        b.scalar("mMiniGamesUnlockable", "i32");
        b.scalar("mVasebreakerUnlocked", "i32");
        b.scalar("mIZombieUnlocked", "i32");
        b.bool("mSeenLeaderboardArrow");
        b.bool("mHasSeenAchievementDialog");
        b.scalar("mSoundVolume", "f64");
        b.scalar("mMusicVolume", "f64");
        b.scalar("mMoneySpent", "i32");
        b.bool("mFirstRun");

        // Five card groups, ten slots each: (SeedType, mImitater flag).
        for (int group = 0; group < 5; group++) {
            for (int slot = 0; slot < 10; slot++) {
                int seed = r.i32();
                r.boolByte("CardInfo.mImitater");
                if (seed < -1 || seed > seedTypeCount + 8) {
                    throw new SaveFormatException("卡片种子索引异常：" + seed);
                }
            }
        }
        String appVersion = r.string16("mSaveStateAppVersionNumber");
        for (int i = 0; i < 3; i++) r.i64(); // touch reward dates

        int firstMagic = r.i32();
        int recordCount = r.i32();
        int lastMagic = r.i32();
        if (firstMagic != LIST_COUNT_MAGIC || lastMagic != LIST_COUNT_MAGIC || recordCount < 0 || recordCount > 32767) {
            throw new SaveFormatException("联机挑战记录列表头异常：" + firstMagic + ", " + recordCount + ", " + lastMagic);
        }
        for (int i = 0; i < recordCount; i++) {
            r.string16("联机挑战记录键");
            r.i32();
        }

        int mailCount = 0;
        String highestAppVersion = null;
        if (version >= 17) b.bool("mCoinAutoCollect");
        if (version >= 20) {
            int highestOffset = r.pos;
            highestAppVersion = r.string16("mHighestAppVersionNumber");
            fields.put("mHighestAppVersionNumber", new Field(
                "mHighestAppVersionNumber", "string", highestOffset, r.pos - highestOffset,
                highestAppVersion, false));
            int mailFirst = r.i32();
            mailCount = r.i32();
            int mailLast = r.i32();
            if (mailFirst != LIST_COUNT_MAGIC || mailLast != LIST_COUNT_MAGIC || mailCount < 0 || mailCount > 32767) {
                throw new SaveFormatException("本地邮件列表头异常：" + mailFirst + ", " + mailCount + ", " + mailLast);
            }
            for (int mailIndex = 0; mailIndex < mailCount; mailIndex++) {
                r.i32(); // mail type
                r.string16("邮件 " + mailIndex + " JSON");
                r.boolByte("邮件 " + mailIndex + " 删除标记");
                r.boolByte("邮件 " + mailIndex + " 已读标记");
                r.i32();
                int rewardFirst = r.i32();
                int rewardCount = r.i32();
                int rewardLast = r.i32();
                if (rewardFirst != LIST_COUNT_MAGIC || rewardLast != LIST_COUNT_MAGIC || rewardCount < 0 || rewardCount > 32767) {
                    throw new SaveFormatException("邮件 " + mailIndex + " 奖励列表头异常");
                }
                for (int reward = 0; reward < rewardCount; reward++) {
                    r.i32();
                    r.i32();
                    r.boolByte("邮件奖励领取标记");
                }
            }
        }

        int finalCheck = r.i32();
        if (finalCheck != FINAL_CHECK) {
            throw new SaveFormatException("存档结尾校验值错误：" + finalCheck + "，应为 " + FINAL_CHECK + "。");
        }
        if (r.pos != data.length) {
            throw new SaveFormatException("存档结尾之后还有 " + (data.length - r.pos) + " 个无法识别的字节。");
        }
        return new ProfileSave(data, version, fields, arrayOffsets, plants, shown, earned,
            (int) numPottedLong, pottedUsed, recordCount, mailCount, appVersion, highestAppVersion);
    }

    private static boolean isBlank(String value) {
        for (int i = 0; i < value.length(); ) {
            int cp = value.codePointAt(i);
            if (!Character.isWhitespace(cp)) return false;
            i += Character.charCount(cp);
        }
        return true;
    }

    public static void checkName(String value) throws SaveFormatException {
        if (value == null) throw new SaveFormatException("玩家名必须是文本。");
        if (isBlank(value)) throw new SaveFormatException("玩家名不能为空。");
        if (value.codePointCount(0, value.length()) > 32) {
            throw new SaveFormatException("玩家名最长 32 个字符。");
        }
        for (int i = 0; i < value.length(); ) {
            int cp = value.codePointAt(i);
            if (cp < 32 || cp == 127) throw new SaveFormatException("玩家名不能包含控制字符或换行。");
            if (cp >= 0xD800 && cp <= 0xDFFF) throw new SaveFormatException("玩家名包含无法编码的字符。");
            i += Character.charCount(cp);
        }
    }

    private static byte[] encodeUtf16Le(String value) {
        return value.getBytes(StandardCharsets.UTF_16LE);
    }

    private static void putInt(byte[] data, int pos, int value) {
        data[pos] = (byte) (value & 0xFF);
        data[pos + 1] = (byte) ((value >>> 8) & 0xFF);
        data[pos + 2] = (byte) ((value >>> 16) & 0xFF);
        data[pos + 3] = (byte) ((value >>> 24) & 0xFF);
    }

    private static void putLong(byte[] data, int pos, long value) {
        for (int i = 0; i < 8; i++) data[pos + i] = (byte) ((value >>> (8 * i)) & 0xFF);
    }

    private static byte[] concat(byte[] prefix, byte[] middle, byte[] suffix) {
        byte[] out = new byte[prefix.length + middle.length + suffix.length];
        System.arraycopy(prefix, 0, out, 0, prefix.length);
        System.arraycopy(middle, 0, out, prefix.length, middle.length);
        System.arraycopy(suffix, 0, out, prefix.length + middle.length, suffix.length);
        return out;
    }

    private static boolean numericValue(Object value) {
        return value instanceof Number && !(value instanceof Double) && !(value instanceof Float);
    }

    private static long validateScalar(String name, Field info, Object rawValue) throws SaveFormatException {
        if ("bool".equals(info.kind)) {
            if (rawValue instanceof Boolean) return ((Boolean) rawValue) ? 1L : 0L;
            if (numericValue(rawValue)) {
                long v = ((Number) rawValue).longValue();
                if (v == 0L || v == 1L) return v;
            }
            throw new SaveFormatException(name + " 只能是布尔值 0 或 1。");
        }
        if (!numericValue(rawValue)) throw new SaveFormatException(name + " 必须是整数。");
        if ("f64".equals(info.kind)) throw new SaveFormatException(name + " 不是整数类型。");
        long value = ((Number) rawValue).longValue();
        long[] range = NUMERIC_RANGES.get(name);
        if (range == null) throw new SaveFormatException("字段 " + name + " 缺少写入范围定义。");
        if (value < range[0] || value > range[1]) {
            throw new SaveFormatException(name + " 必须在 " + range[0] + " 到 " + range[1] + " 之间（收到 " + value + "）。");
        }
        return value;
    }

    /** Return a new, fully validated save with changes applied to editable fields only. */
    public static byte[] applyChanges(byte[] raw, Map<String, Object> changes) throws SaveFormatException {
        ProfileSave original = parse(raw);
        byte[] result = raw;
        if (changes == null) changes = new HashMap<String, Object>();

        if (changes.containsKey("mName")) {
            Object rawName = changes.get("mName");
            if (!(rawName instanceof String)) throw new SaveFormatException("玩家名必须是文本。");
            String newName = (String) rawName;
            if (!newName.equals(original.name())) {
                checkName(newName);
                byte[] encoded = encodeUtf16Le(newName);
                byte[] segment = new byte[4 + encoded.length];
                putInt(segment, 0, encoded.length);
                System.arraycopy(encoded, 0, segment, 4, encoded.length);
                Field nameInfo = original.fields.get("mName");
                int start = nameInfo.offset;
                int end = start + nameInfo.size;
                result = concat(Arrays.copyOfRange(result, 0, start), segment, Arrays.copyOfRange(result, end, result.length));
                original = parse(result);
            }
        }

        byte[] work = null;
        for (Map.Entry<String, Object> entry : changes.entrySet()) {
            String name = entry.getKey();
            Object rawValue = entry.getValue();
            if ("mName".equals(name)) continue;
            if ("mPlantTypesUsed".equals(name)) {
                if (!EDITABLE_FIELDS.contains(name)) throw new SaveFormatException("字段 " + name + " 不允许由修改器写入。");
                boolean[] values = new boolean[49];
                if (rawValue instanceof Boolean) {
                    Arrays.fill(values, (Boolean) rawValue);
                } else if (rawValue instanceof boolean[]) {
                    boolean[] supplied = (boolean[]) rawValue;
                    if (supplied.length != 49) throw new SaveFormatException("mPlantTypesUsed 必须包含 49 个布尔值。");
                    values = supplied;
                } else if (rawValue instanceof Boolean[]) {
                    Boolean[] supplied = (Boolean[]) rawValue;
                    if (supplied.length != 49) throw new SaveFormatException("mPlantTypesUsed 必须包含 49 个布尔值。");
                    for (int i = 0; i < 49; i++) values[i] = Boolean.TRUE.equals(supplied[i]);
                } else {
                    throw new SaveFormatException("mPlantTypesUsed 需要布尔值或长度为 49 的布尔列表。");
                }
                if (work == null) work = result.clone();
                int offset = original.arrayOffsets.get("mPlantTypesUsed");
                for (int index = 0; index < 49; index++) work[offset + index] = (byte) (values[index] ? 1 : 0);
                continue;
            }
            Field info = original.fields.get(name);
            if (info == null) throw new SaveFormatException("未知字段：" + name);
            if (!info.editable) throw new SaveFormatException("字段 " + name + " 是只读的。");
            long validated = validateScalar(name, info, rawValue);
            if (work == null) work = result.clone();
            if ("bool".equals(info.kind)) {
                work[info.offset] = (byte) validated;
            } else if ("i32".equals(info.kind) || "u32".equals(info.kind)) {
                putInt(work, info.offset, (int) validated);
            } else if ("i64".equals(info.kind)) {
                putLong(work, info.offset, validated);
            } else {
                throw new SaveFormatException("字段 " + name + " 的写入类型不受支持。");
            }
        }
        if (work != null) result = work;

        if (Arrays.equals(result, original.raw) && !changes.containsKey("mName")) return result;
        ProfileSave patched = parse(result);
        if (changes.containsKey("mName")) {
            String expectedName = (String) changes.get("mName");
            if (!patched.name().equals(expectedName)) throw new SaveFormatException("写入后回读玩家名不一致。");
        }
        for (Map.Entry<String, Object> entry : changes.entrySet()) {
            String name = entry.getKey();
            Object rawValue = entry.getValue();
            if ("mName".equals(name)) continue;
            if ("mPlantTypesUsed".equals(name)) {
                boolean[] expected = new boolean[49];
                if (rawValue instanceof Boolean) Arrays.fill(expected, (Boolean) rawValue);
                else if (rawValue instanceof boolean[]) expected = (boolean[]) rawValue;
                else if (rawValue instanceof Boolean[]) {
                    Boolean[] supplied = (Boolean[]) rawValue;
                    for (int i = 0; i < 49; i++) expected[i] = Boolean.TRUE.equals(supplied[i]);
                }
                if (!Arrays.equals(patched.plantTypesUsed, expected)) {
                    throw new SaveFormatException("写入后回读 mPlantTypesUsed 不一致。");
                }
                continue;
            }
            Field info = patched.fields.get(name);
            if ("bool".equals(info.kind)) {
                boolean expectedBool;
                if (rawValue instanceof Boolean) expectedBool = (Boolean) rawValue;
                else expectedBool = ((Number) rawValue).longValue() != 0L;
                if (((Boolean) info.value).booleanValue() != expectedBool) {
                    throw new SaveFormatException("写入后回读 " + name + " 不一致。");
                }
            } else if (patched.getLong(name) != ((Number) rawValue).longValue()) {
                throw new SaveFormatException("写入后回读 " + name + " 不一致。");
            }
        }
        if (patched.getLong("mMiniGamesUnlocked") > patched.getLong("mMiniGamesUnlockable")) {
            throw new SaveFormatException("小游戏已解锁数不能大于可解锁上限。");
        }
        return result;
    }
}
