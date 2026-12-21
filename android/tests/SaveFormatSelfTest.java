import com.awake1mg.pgvz.SaveFormat;
import com.awake1mg.pgvz.SaveFormat.ProfileSave;
import com.awake1mg.pgvz.SaveFormat.SaveFormatException;
import java.nio.file.*;
import java.util.*;

public class SaveFormatSelfTest {
    static int passed = 0, failed = 0;
    static void check(String name, boolean ok) {
        if (ok) { passed++; System.out.println("PASS " + name); }
        else { failed++; System.out.println("FAIL " + name); }
    }
    static Map<String,Object> changes() {
        Map<String,Object> m = new LinkedHashMap<String,Object>();
        m.put("mName", "新名字A");
        m.put("mCoins", 123456L);
        m.put("mLevel", 50L);
        m.put("mFinishedAdventure", 7L);
        m.put("mZombiesKilled", Long.MAX_VALUE);
        m.put("mMoneySpent", 2147483647L);
        m.put("mMiniGamesUnlockable", 20L);
        m.put("mMiniGamesUnlocked", 20L);
        m.put("mVasebreakerUnlocked", 10L);
        m.put("mIZombieUnlocked", 10L);
        m.put("mHasUnlockedMinigames", Boolean.TRUE);
        m.put("mAdventureModeHard", Boolean.TRUE);
        m.put("mPlantTypesUsed", Boolean.TRUE);
        return m;
    }
    public static void main(String[] args) throws Exception {
        Path dir = Paths.get(args[0]);
        for (String label : new String[]{"v16", "v21"}) {
            byte[] raw = Files.readAllBytes(dir.resolve(label + ".dat"));
            ProfileSave p = SaveFormat.parse(raw);
            check(label + " version", p.version == (label.equals("v16") ? 16 : 21));
            check(label + " name", p.name().equals("DemoPlayer"));
            check(label + " coins", p.getLong("mCoins") == 100L);
            check(label + " level", p.getLong("mLevel") == 1L);
            check(label + " almanac", p.plantTypesUsed.length == 49);
            check(label + " minigame limit", p.getLong("mMiniGamesUnlockable") == 0L);
            check(label + " old bool present", p.getBool("mHasUsedCheatKeys") == false);
            check(label + " new option present only in v21", (p.fields.containsKey("mClassicSeedChooser") == label.equals("v21")));
            check(label + " mail count", p.mailCount == (label.equals("v21") ? 1 : 0));
            check(label + " no-change identity", Arrays.equals(SaveFormat.applyChanges(raw, new HashMap<String,Object>()), raw));
            byte[] out = SaveFormat.applyChanges(raw, changes());
            byte[] expected = Files.readAllBytes(dir.resolve(label + "_expected.dat"));
            check(label + " matches Python byte-for-byte (" + out.length + " bytes)", Arrays.equals(out, expected));
            ProfileSave q = SaveFormat.parse(out);
            check(label + " readback name", q.name().equals("新名字A"));
            check(label + " readback coins", q.getLong("mCoins") == 123456L);
            check(label + " readback level", q.getLong("mLevel") == 50L);
            check(label + " readback kills", q.getLong("mZombiesKilled") == Long.MAX_VALUE);
            check(label + " readback bools", q.getBool("mHasUnlockedMinigames") && !q.getBool("mHasUnlockedPuzzleMode") && q.getBool("mAdventureModeHard"));
            check(label + " readback almanac", q.plantTypesUsed.length == 49 && q.plantTypesUsed[48] && !q.shownAchievements[0]);
            check(label + " mail preserved", q.mailCount == p.mailCount && Objects.equals(q.appVersion, p.appVersion));
        }
        // Individual edits and validation boundaries
        byte[] raw = Files.readAllBytes(dir.resolve("v16.dat"));
        Map<String,Object> one = new HashMap<String,Object>();
        one.put("mCoins", 999999L);
        ProfileSave p2 = SaveFormat.parse(SaveFormat.applyChanges(raw, one));
        check("coins upper bound accepted", p2.getLong("mCoins") == 999999L);
        one.put("mCoins", 1000000L);
        boolean threw = false;
        try { SaveFormat.applyChanges(raw, one); } catch (SaveFormatException e) { threw = true; }
        check("coins out of range rejected", threw);
        one.put("mCoins", -1L); threw = false;
        try { SaveFormat.applyChanges(raw, one); } catch (SaveFormatException e) { threw = true; }
        check("negative coins rejected", threw);

        Map<String,Object> unlock = new HashMap<String,Object>();
        unlock.put("mMiniGamesUnlockable", 1L);
        unlock.put("mMiniGamesUnlocked", 2L);
        threw = false;
        try { SaveFormat.applyChanges(raw, new HashMap<String,Object>(unlock)); } catch (SaveFormatException e) { threw = true; }
        // Only unlocked changed => original limit 0, unlock count 2 > 0 must be rejected.
        check("unlocked > limit rejected", threw);
        unlock.clear(); unlock.put("mMiniGamesUnlocked", 1L); unlock.put("mMiniGamesUnlockable", 1L);
        p2 = SaveFormat.parse(SaveFormat.applyChanges(raw, unlock));
        check("valid counters accepted", p2.getLong("mMiniGamesUnlocked") == 1L);

        Map<String,Object> ro = new HashMap<String,Object>(); ro.put("mId", 5L); threw = false;
        try { SaveFormat.applyChanges(raw, ro); } catch (SaveFormatException e) { threw = true; }
        check("read-only identity rejected", threw);
        Map<String,Object> badname = new HashMap<String,Object>(); badname.put("mName", "   "); threw = false;
        try { SaveFormat.applyChanges(raw, badname); } catch (SaveFormatException e) { threw = true; }
        check("blank name rejected", threw);
        badname.put("mName", "一二三四五六七八九十一二三四五六七八九十一二三四五六七八九十一二三"); threw = false;
        try { SaveFormat.applyChanges(raw, badname); } catch (SaveFormatException e) { threw = true; }
        check("name longer than 32 rejected", threw);
        Map<String,Object> shortName = new HashMap<String,Object>(); shortName.put("mName", "短");
        ProfileSave p3 = SaveFormat.parse(SaveFormat.applyChanges(raw, shortName));
        check("short rename accepted", p3.name().equals("短") && p3.getLong("mCoins") == 100L);

        for (String bad : new String[]{"bad_check.dat", "bad_magic.dat", "truncated.dat"}) {
            threw = false;
            try { SaveFormat.parse(Files.readAllBytes(dir.resolve(bad))); } catch (SaveFormatException e) { threw = true; }
            check("reject " + bad, threw);
        }
        // Name resize followed by a numeric edit in one call (offsets shift after rename).
        Map<String,Object> both = new LinkedHashMap<String,Object>();
        both.put("mName", "新名字A");
        both.put("mCoins", 42L);
        ProfileSave p4 = SaveFormat.parse(SaveFormat.applyChanges(raw, both));
        check("rename + edit offsets", p4.name().equals("新名字A") && p4.getLong("mCoins") == 42L && p4.getLong("mZombiesKilled") == 42L);
        System.out.println("SUMMARY passed=" + passed + " failed=" + failed);
        if (failed != 0) System.exit(1);
    }
}
