package dev.steady.keys;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.util.AtomicFile;
import dev.steady.keys.core.*;
import dev.steady.keys.core.Crossing.*;
import dev.steady.keys.core.SwipeProfile.Observation;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** All database access is serialized on IO. One transaction per stroke, never rewrite a previous round. */
final class CrossingFile {
    static final ExecutorService IO = Executors.newSingleThreadExecutor();
    static final String SKY = "sky", NIGHT = "night", TAPS = "taps";
    static String title(String game) {
        return TAPS.equals(game) ? "Tap Routes" : SKY.equals(game) ? "Sky Routes" : "Night Crossing";
    }
    private static SQLiteDatabase database;
    private static SwipeProfile cached;
    private static TapProfile tapCache;
    private static TapProfile.Builder tapGames;
    private final File directory;
    private final SharedPreferences settings;

    CrossingFile(Context context) {
        directory = context.getNoBackupFilesDir();
        settings = context.getSharedPreferences("swipes", Context.MODE_PRIVATE);
    }

    boolean enabled() { return settings.getBoolean("useCrossing", true); }

    void setEnabled(boolean enabled) {
        settings.edit().putBoolean("useCrossing", enabled).apply();
    }

    record Round(long id, String game, int number, List<String> lines, List<Prompt> prompts,
                 List<GameGuess> guesses) {
        boolean complete() { return guesses.size() == prompts.size(); }
    }

    record Stats(int completed, int swipes, int sentences) {}
    record Draft(String text,int caret,String segments) {
        static final Draft EMPTY=new Draft("",0,"[]");
    }

    private static List<Prompt> prompts(String game,List<String> lines) {
        return TAPS.equals(game) ? TapRoutes.prompts(lines) : Crossing.prompts(lines);
    }

    private SQLiteDatabase db() throws IOException, JSONException {
        if (database != null) return database;
        SQLiteDatabase d = SQLiteDatabase.openOrCreateDatabase(new File(directory, "rounds.db"), null);
        try {
            if (d.getVersion() == 0) {
                d.beginTransaction();
                try {
                    d.execSQL("CREATE TABLE rounds(id INTEGER PRIMARY KEY, game TEXT NOT NULL, number INTEGER NOT NULL, " +
                            "lines TEXT NOT NULL, total INTEGER NOT NULL, UNIQUE(game,number))");
                    d.execSQL("CREATE TABLE attempts(id INTEGER PRIMARY KEY, round_id INTEGER NOT NULL, step INTEGER NOT NULL, " +
                            "active INTEGER NOT NULL DEFAULT 1, target TEXT NOT NULL, route TEXT NOT NULL, choices TEXT NOT NULL, " +
                            "trained INTEGER NOT NULL, capture TEXT NOT NULL, x0 REAL, y0 REAL, x1 REAL, y1 REAL)");
                    d.execSQL("CREATE UNIQUE INDEX live ON attempts(round_id,step) WHERE active=1");
                    d.execSQL("CREATE INDEX by_round ON attempts(round_id,active,step)");
                    migrate(d);
                    d.setVersion(1);
                    d.setTransactionSuccessful();
                } finally { d.endTransaction(); }
            }
            if (d.getVersion() != 1) throw new IOException("Unknown round archive");
            // Optional drafts are separate from immutable attempts and never exported.
            d.execSQL("CREATE TABLE IF NOT EXISTS tap_drafts(round_id INTEGER PRIMARY KEY, step INTEGER NOT NULL, capture TEXT NOT NULL)");
            database = d;
            return d;
        } finally { if (database == null) d.close(); }
    }

    // Import the previous version exactly once. Keep its original file untouched.
    private void migrate(SQLiteDatabase d) throws IOException, JSONException {
        AtomicFile file = new AtomicFile(new File(directory, "crossing-v1.json"));
        if (!file.getBaseFile().exists()) return;
        JSONObject root = new JSONObject(new String(file.readFully(), StandardCharsets.UTF_8));
        if (root.getInt("version") != 1 || !Board.OLD_LAYOUT.equals(root.getString("layout")))
            throw new IOException("Unknown calibration file");
        JSONArray steps = root.getJSONArray("attempts");
        Round old = create(d, NIGHT, 1);
        for (int i = 0; i < steps.length(); i++) {
            JSONObject entry = steps.getJSONObject(i);
            if (i >= old.prompts.size()) throw new IOException("Too many attempts");
            Prompt prompt = old.prompts.get(i);
            if (!prompt.word().equals(entry.getString("target")) || !prompt.before().equals(entry.getString("context")))
                throw new IOException("Prompt mismatch");
            boolean skip = entry.getBoolean("skipped");
            Trace trace = null;
            if (!skip) {
                JSONArray points = entry.getJSONArray("points");
                List<Sample> samples = new ArrayList<>();
                for (int j = 0; j < points.length(); j++) {
                    JSONArray p = points.getJSONArray(j);
                    samples.add(new Sample((float)p.getDouble(0), (float)p.getDouble(1), p.getLong(2)));
                }
                trace = new Trace((float)entry.getDouble("columnPx"), (float)entry.getDouble("rowPx"), samples);
            }
            insert(d, old, i, trace, new GameGuess(skip ? "skip" : "legacy", List.of()), 0, entry);
        }
    }

    private static Round create(SQLiteDatabase d, String game, int number) {
        List<String> lines = NIGHT.equals(game) ? List.of(Crossing.LINES) : SkyRoutes.lines(number);
        List<Prompt> prompts = prompts(game,lines);
        ContentValues values = new ContentValues();
        values.put("game", game);
        values.put("number", number);
        values.put("lines", new JSONArray(lines).toString());
        values.put("total", prompts.size());
        return new Round(d.insertOrThrow("rounds", null, values), game, number, lines, prompts, new ArrayList<>());
    }

    private static List<String> strings(String json) throws JSONException {
        JSONArray array = new JSONArray(json);
        List<String> result = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) result.add(array.getString(i));
        return List.copyOf(result);
    }

    Round latest(String game, boolean next) throws JSONException, IOException {
        return readRound(game, 0, next);
    }

    record Entry(String game, int number, int count, int total) {
        String label() {
            return title(game) + "  ·  " + number
                    + (count == total ? "    ✓" : "    " + count + "/" + total);
        }
    }

    List<Entry> history() throws IOException, JSONException {
        List<Entry> list = new ArrayList<>();
        try (Cursor c = db().rawQuery("SELECT r.game,r.number,count(*),r.total FROM rounds r " +
                "JOIN attempts a ON r.id=a.round_id WHERE a.active=1 GROUP BY r.id ORDER BY r.id DESC", null)) {
            while (c.moveToNext()) list.add(new Entry(c.getString(0), c.getInt(1), c.getInt(2), c.getInt(3)));
        }
        return list;
    }

    Round readRound(String game, int requested, boolean next) throws IOException, JSONException {
        SQLiteDatabase d = db();
        String query = "SELECT id,number,lines FROM rounds WHERE game=?";
        String[] args = {game};
        if (requested > 0) {
            query += " AND number=?";
            args = new String[]{game, Integer.toString(requested)};
        }
        try (Cursor rows = d.rawQuery(query + " ORDER BY number DESC LIMIT 1", args)) {
            if (!rows.moveToFirst()) return next ? create(d, game, 1) : null;
            long id = rows.getLong(0);
            int number = rows.getInt(1);
            List<String> lines = strings(rows.getString(2));
            List<GameGuess> guesses = new ArrayList<>();
            try (Cursor c = d.rawQuery("SELECT step,route,choices FROM attempts WHERE round_id=? AND active=1 ORDER BY step",
                    new String[]{Long.toString(id)})) {
                while (c.moveToNext()) {
                    if (c.getInt(0) != guesses.size()) throw new IOException("Round has a gap");
                    guesses.add(new GameGuess(c.getString(1), strings(c.getString(2))));
                }
            }
            Round round = new Round(id, game, number, lines, prompts(game,lines), guesses);
            return next && round.complete() ? create(d, game, number+1) : round;
        }
    }

    Stats stats() throws IOException, JSONException {
        try (Cursor c = db().rawQuery("SELECT (SELECT count(*) FROM rounds r WHERE r.total=" +
                "(SELECT count(*) FROM attempts a WHERE a.round_id=r.id AND a.active=1)), " +
                "(SELECT count(*) FROM attempts WHERE active=1 AND route NOT IN ('skip','sentence')), " +
                "(SELECT count(*) FROM attempts WHERE active=1 AND route='sentence')", null)) {
            c.moveToFirst();
            return new Stats(c.getInt(0), c.getInt(1), c.getInt(2));
        }
    }

    Draft draft(Round round) throws IOException, JSONException {
        try (Cursor c=db().rawQuery("SELECT capture FROM tap_drafts WHERE round_id=? AND step=?",
                new String[]{Long.toString(round.id),Integer.toString(round.guesses.size())})) {
            if (!c.moveToFirst()) return Draft.EMPTY;
            JSONObject data=new JSONObject(c.getString(0));
            return new Draft(data.getString("typed"),data.getInt("caret"),data.getJSONArray("segments").toString());
        }
    }

    void saveSentence(Round round, int step, TapCapture capture, boolean submit) throws IOException, JSONException {
        SQLiteDatabase d=db();
        JSONObject data=capture.json(round.lines.get(step));
        if (!submit) {
            d.execSQL("INSERT OR REPLACE INTO tap_drafts VALUES(?,?,?)",
                    new Object[]{round.id,step,data.toString()});
            return;
        }
        d.beginTransaction();
        try {
            insert(d,round,step,null,new GameGuess("sentence",List.of(capture.text())),0,data);
            d.delete("tap_drafts","round_id=?",new String[]{Long.toString(round.id)});
            d.setTransactionSuccessful();
        } finally { d.endTransaction(); }
        if (step+1==round.lines.size()) { tapCache=null; tapGames=null; }
    }

    boolean tapsEnabled() { return settings.getBoolean("tapCalibration",true); }
    void tapsEnabled(boolean use) { settings.edit().putBoolean("tapCalibration",use).apply(); }

    // Completed Tap Routes rounds only. The current game has no way to supply
    // its prompt or its unsaved draft to the decoder.
    TapProfile tapProfile() {
        if (!tapsEnabled()) return TapProfile.GENERIC;
        if (tapCache!=null) return tapCache;
        TapProfile.Builder builder=tapBuilder();
        return tapCache=builder==null ? TapProfile.GENERIC : builder.build();
    }

    /** The game observations alone, for merging with what ordinary typing has taught. Null on failure. */
    TapProfile.Builder tapBuilder() {
        if (!tapsEnabled()) return new TapProfile.Builder();
        if (tapGames!=null) return tapGames;
        TapProfile.Builder builder=new TapProfile.Builder();
        String sql="SELECT a.capture FROM attempts a JOIN rounds r ON r.id=a.round_id "+
                "WHERE r.game='taps' AND a.active=1 AND a.route='sentence' AND r.total="+
                "(SELECT count(*) FROM attempts b WHERE b.round_id=r.id AND b.active=1) "+
                "ORDER BY a.id DESC LIMIT 96";
        try (Cursor c=db().rawQuery(sql,null)) {
            while (c.moveToNext()) {
                try { trainTaps(builder,new JSONObject(c.getString(0))); }
                catch (JSONException ignored) { /* Skip an unsupported capture. */ }
            }
            return tapGames=builder;
        } catch (IOException | JSONException | android.database.SQLException ex) {
            return null;
        }
    }

    private static void trainTaps(TapProfile.Builder builder,JSONObject data) throws JSONException {
        JSONArray parts=data.getJSONArray("segments");
        if (parts.length()!=1 || data.getInt("caret")!=data.getString("typed").length()) return;
        JSONArray events=parts.getJSONObject(0).getJSONArray("actions");
        StringBuilder keys=new StringBuilder();
        List<Board.Point> points=new ArrayList<>();
        for (int i=0;i<events.length();i++) {
            JSONObject e=events.getJSONObject(i);
            String key=e.getString("key");
            if (e.getString("result").startsWith("Hold")) return;
            if (key.equals("enter") || key.equals("mode") || key.equals("more") || key.equals(Board.PAD)) continue;
            if (key.equals("delete")) {
                if (!points.isEmpty()) {
                    points.remove(points.size()-1);
                    keys.setLength(points.size());
                }
                continue;
            }
            if (key.length()!=1) return; // Includes prediction picks and cursor moves.
            JSONArray point=e.getJSONArray("points").getJSONArray(0);
            keys.append(key);
            // Letters that have moved since are too far from their keys to count.
            points.add(e.getInt("layer")==0 || e.getInt("layer")==Board.LETTERS.layer() ?
                    new Board.Point((float)point.getDouble(0),(float)point.getDouble(1)) : null);
        }
        builder.add(data.getString("target"),keys.toString(),points);
    }

    void append(Round round, int index, Trace trace, GameGuess guess, int trained) throws IOException, JSONException {
        Prompt p = round.prompts.get(index);
        JSONObject entry = new JSONObject().put("decoderVersion", BuildConfig.VERSION_NAME).put("layout", Board.LAYOUT)
                .put("line", p.line()).put("offset", p.start())
                .put("sentence", p.text()).put("target", p.word()).put("context", p.before()).put("skipped", trace == null);
        if (trace != null) {
            JSONArray points = new JSONArray();
            for (Sample sample : trace.samples())
                points.put(new JSONArray().put(sample.x()).put(sample.y()).put(sample.ms()));
            entry.put("columnPx", trace.columnPx()).put("rowPx", trace.rowPx()).put("points", points);
        }
        insert(db(), round, index, trace, guess, trained, entry);
        cached = null;
    }

    private static void insert(SQLiteDatabase d, Round round, int step, Trace trace, GameGuess guess, int trained,
                               JSONObject entry) {
        ContentValues row = new ContentValues();
        String word = round.prompts.get(step).word();
        row.put("round_id", round.id);
        row.put("step", step);
        row.put("target", word);
        row.put("route", guess.route());
        row.put("choices", new JSONArray(guess.words()).toString());
        row.put("trained", trained);
        row.put("capture", entry.toString());
        if (trace != null && trace.excursion() >= .68f) {
            Observation o = Observation.from(word, trace);
            row.put("x0", o.x0()); row.put("y0", o.y0());
            row.put("x1", o.x1()); row.put("y1", o.y1());
        }
        d.insertOrThrow("attempts", null, row);
    }

    void undo(long id, int step) throws IOException, JSONException {
        ContentValues removed = new ContentValues();
        removed.put("active", 0);
        if (db().update("attempts", removed, "round_id=? AND step=? AND active=1",
                new String[]{Long.toString(id), Integer.toString(step)}) != 1) throw new IOException("Missing attempt");
        cached = null;
    }

    SwipeProfile profile() {
        try { return profileBefore(Long.MAX_VALUE); }
        catch (IOException | JSONException | android.database.SQLException e) { return SwipeProfile.GENERIC; }
    }

    // Freeze the game profile at the start of each round, even after pause or rotation.
    SwipeProfile profileBefore(long id) throws IOException, JSONException {
        if (!enabled()) return SwipeProfile.GENERIC;
        if (id == Long.MAX_VALUE && cached != null) return cached;
        List<Observation> observations = new ArrayList<>();
        // Y and Z traded places. Older swipes that start or end there would pull on the wrong keys.
        try (Cursor c = db().rawQuery("SELECT target,x0,y0,x1,y1 FROM attempts WHERE active=1 AND x0 IS NOT NULL " +
                "AND (instr(capture,'" + Board.LAYOUT + "')>0 OR target NOT GLOB '[yz]*' AND target NOT GLOB '*[yz]') " +
                "AND round_id<? ORDER BY id DESC LIMIT 2048", new String[]{Long.toString(id)})) {
            while (c.moveToNext()) observations.add(new Observation(c.getString(0), c.getFloat(1),
                    c.getFloat(2), c.getFloat(3), c.getFloat(4)));
        }
        SwipeProfile result = SwipeProfile.fit(observations);
        if (id == Long.MAX_VALUE) cached = result;
        return result;
    }

    /** Streaming JSON Lines, including marked retries. Memory is bounded by a single attempt. */
    void exportTo(OutputStream stream) throws IOException, JSONException {
        Writer writer = new BufferedWriter(new OutputStreamWriter(stream, StandardCharsets.UTF_8));
        try (Cursor c = db().rawQuery("SELECT r.game,r.number,a.step,a.active,a.route,a.choices,a.trained,a.capture,a.id,r.id " +
                "FROM attempts a JOIN rounds r ON r.id=a.round_id ORDER BY a.id", null)) {
            while (c.moveToNext()) {
                JSONObject row = new JSONObject(c.getString(7)).put("version", 2);
                if (!row.has("layout")) row.put("layout", Board.OLD_LAYOUT);
                row.put("game", c.getString(0)).put("round", c.getInt(1)).put("step", c.getInt(2))
                        .put("active", c.getInt(3)==1).put("route", c.getString(4)).put("choices", new JSONArray(c.getString(5)))
                        .put("profileCount", c.getInt(6)).put("id", c.getLong(8)).put("roundId", c.getLong(9));
                writer.write(row.toString());
                writer.write('\n');
            }
        }
        writer.flush();
    }
}
