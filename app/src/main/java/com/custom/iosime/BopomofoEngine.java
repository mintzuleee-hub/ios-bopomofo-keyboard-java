package com.custom.iosime;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class BopomofoEngine {
    private static final String DB_ZH = "phonetic.db";
    private static final String DB_EN = "dictionary.db";
    private SQLiteDatabase dbZh;
    private SQLiteDatabase dbEn;
    private final Context context;

    private static final Map<String, String> BPMF_MAP = new HashMap<>();

    static {
        BPMF_MAP.put("ㄅ", "1"); BPMF_MAP.put("ㄆ", "q"); BPMF_MAP.put("ㄇ", "a"); BPMF_MAP.put("ㄈ", "z");
        BPMF_MAP.put("ㄉ", "2"); BPMF_MAP.put("ㄊ", "w"); BPMF_MAP.put("ㄋ", "s"); BPMF_MAP.put("ㄌ", "x");
        BPMF_MAP.put("ㄍ", "e"); BPMF_MAP.put("ㄎ", "d"); BPMF_MAP.put("ㄏ", "c"); BPMF_MAP.put("ㄐ", "r");
        BPMF_MAP.put("ㄑ", "f"); BPMF_MAP.put("ㄒ", "v"); BPMF_MAP.put("ㄓ", "5"); BPMF_MAP.put("ㄔ", "t");
        BPMF_MAP.put("ㄕ", "g"); BPMF_MAP.put("ㄖ", "b"); BPMF_MAP.put("ㄗ", "y"); BPMF_MAP.put("ㄘ", "h");
        BPMF_MAP.put("ㄙ", "n"); BPMF_MAP.put("ㄧ", "u"); BPMF_MAP.put("ㄨ", "j"); BPMF_MAP.put("ㄩ", "m");
        BPMF_MAP.put("ㄚ", "8"); BPMF_MAP.put("ㄛ", "i"); BPMF_MAP.put("ㄜ", "k"); BPMF_MAP.put("ㄝ", ",");
        BPMF_MAP.put("ㄞ", "9"); BPMF_MAP.put("ㄟ", "o"); BPMF_MAP.put("ㄠ", "l"); BPMF_MAP.put("ㄡ", ".");
        BPMF_MAP.put("ㄢ", "0"); BPMF_MAP.put("ㄣ", "p"); BPMF_MAP.put("ㄤ", ";"); BPMF_MAP.put("ㄥ", "/");
        BPMF_MAP.put("ㄦ", "-"); BPMF_MAP.put("ˊ", "6"); BPMF_MAP.put("ˇ", "3"); BPMF_MAP.put("ˋ", "4");
        BPMF_MAP.put("˙", "7");
    }

    public BopomofoEngine(Context context) {
        this.context = context;
        initDatabases();
    }

    private void initDatabases() {
        copyAssetDb(DB_ZH);
        copyAssetDb(DB_EN);
        try {
            dbZh = SQLiteDatabase.openDatabase(context.getDatabasePath(DB_ZH).getPath(), null, SQLiteDatabase.OPEN_READONLY);
        } catch (Exception e) {}
        try {
            dbEn = SQLiteDatabase.openDatabase(context.getDatabasePath(DB_EN).getPath(), null, SQLiteDatabase.OPEN_READONLY);
        } catch (Exception e) {}
    }

    private void copyAssetDb(String dbName) {
        File dbFile = context.getDatabasePath(dbName);
        if (!dbFile.exists() || dbFile.length() < 1000) {
            dbFile.getParentFile().mkdirs();
            try (InputStream is = context.getAssets().open(dbName);
                 FileOutputStream fos = new FileOutputStream(dbFile)) {
                byte[] buffer = new byte[16384];
                int read;
                while ((read = is.read(buffer)) != -1) {
                    fos.write(buffer, 0, read);
                }
            } catch (Exception e) {}
        }
    }

    public String convertBpmfToCode(String bpmf) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < bpmf.length(); i++) {
            String ch = String.valueOf(bpmf.charAt(i));
            sb.append(BPMF_MAP.getOrDefault(ch, ch));
        }
        return sb.toString();
    }

    public List<CandidateItem> getCandidates(String bopomofoQuery) {
        List<CandidateItem> list = new ArrayList<>();
        if (dbZh == null || !dbZh.isOpen() || bopomofoQuery == null || bopomofoQuery.isEmpty()) return list;

        // 針對連打字串進行最長前綴比對；每個長度同時嘗試「含聲調」與「去聲調」兩種編碼，
        // 因為詞語資料庫裡有些詞條是不含聲調數字的簡碼，含聲調比對會直接落空。
        for (int len = bopomofoQuery.length(); len >= 1; len--) {
            String subBpmf = bopomofoQuery.substring(0, len);
            String subCode = convertBpmfToCode(subBpmf);
            queryPhonetic(subCode, subCode + "%", len, list);
            String strippedCode = stripTones(subCode);
            if (!strippedCode.equals(subCode)) {
                queryPhonetic(strippedCode, strippedCode + "%", len, list);
            }
        }
        return list;
    }

    // 聲調在編碼裡固定用 3/4/6/7 這四個數字，其餘符號從未使用這幾個數字，去除它們是安全的
    private String stripTones(String code) {
        return code.replaceAll("[3467]", "");
    }

    private void queryPhonetic(String exactCode, String prefixCode, int consumedLen, List<CandidateItem> list) {
        Cursor cursor = null;
        try {
            cursor = dbZh.rawQuery(
                "SELECT word, related FROM phonetic WHERE word IS NOT NULL AND (code = ? OR code LIKE ?) ORDER BY (code = ?) DESC, length(word) DESC, score DESC LIMIT 40",
                new String[]{ exactCode, prefixCode, exactCode }
            );
            while (cursor.moveToNext()) {
                String word = cursor.getString(0);
                if (word != null && !word.isEmpty() && !containsWord(list, word)) {
                    list.add(new CandidateItem(word, consumedLen));
                }
                String related = cursor.getString(1);
                if (related != null && !related.isEmpty()) {
                    String[] relWords = related.split("\\|");
                    for (String r : relWords) {
                        if (!r.isEmpty() && !containsWord(list, r) && list.size() < 50) {
                            list.add(new CandidateItem(r, consumedLen));
                        }
                    }
                }
            }
        } catch (Exception e) {
        } finally {
            if (cursor != null) cursor.close();
        }
    }

    public List<CandidateItem> getAssociationWords(String lastWord) {
        List<CandidateItem> list = new ArrayList<>();
        if (dbZh == null || !dbZh.isOpen() || lastWord == null || lastWord.isEmpty()) return list;

        Cursor cursor = null;
        try {
            cursor = dbZh.rawQuery(
                "SELECT related FROM phonetic WHERE word = ? AND related IS NOT NULL LIMIT 1",
                new String[]{ lastWord }
            );
            if (cursor.moveToFirst()) {
                String related = cursor.getString(0);
                if (related != null && !related.isEmpty()) {
                    String[] relWords = related.split("\\|");
                    for (String r : relWords) {
                        if (!r.isEmpty() && !containsWord(list, r)) {
                            list.add(new CandidateItem(r, 0));
                        }
                    }
                }
            }
        } catch (Exception e) {}
        finally {
            if (cursor != null) cursor.close();
        }
        return list;
    }

    public List<CandidateItem> getEnglishCandidates(String prefix) {
        List<CandidateItem> list = new ArrayList<>();
        if (prefix == null || prefix.isEmpty()) return list;

        if (dbEn != null && dbEn.isOpen()) {
            try (Cursor cursor = dbEn.rawQuery(
                "SELECT word FROM dictionary_data WHERE word LIKE ? ORDER BY length(word) ASC, basescore DESC LIMIT 30",
                new String[]{ prefix.toLowerCase() + "%" })) {
                while (cursor.moveToNext()) {
                    String w = cursor.getString(0);
                    if (!containsWord(list, w)) list.add(new CandidateItem(w, prefix.length()));
                }
            } catch (Exception e) {}
        }
        return list;
    }

    private boolean containsWord(List<CandidateItem> list, String word) {
        for (CandidateItem item : list) {
            if (item.text.equals(word)) return true;
        }
        return false;
    }

    public static class CandidateItem {
        public String text;
        public int consumedLength;

        public CandidateItem(String text, int consumedLength) {
            this.text = text;
            this.consumedLength = consumedLength;
        }
    }
}
