package dev.steady.keys;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;
import dev.steady.keys.core.Board;
import dev.steady.keys.core.ReplayText.Edit;
import dev.steady.keys.core.Crossing.Sample;
import java.io.*;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** A visibly armed, editor-local ring of input actions. Never read the host's text into this log. */
final class ReplayLog {
    private static final int LIMIT = 200, MAX_POINTS = 384;
    private static final java.util.concurrent.ExecutorService IO = Executors.newSingleThreadExecutor();
    static final class Action {
        final int layer;
        final long down;
        final boolean upper;
        String label, key="";
        String[] beforeChoices = {}, choices = {};
        boolean legacy;
        final List<Edit> edits=new ArrayList<>();
        final List<Sample> path = new ArrayList<>();
        Action(int layer, boolean upper, long down, String label) {
            this.layer=layer; this.upper=upper; this.down=down; this.label=label;
        }
        void point(float x, float y, long ms) {
            Sample s = new Sample(x,y,Math.max(0,Math.min(ms,10000)));
            if (path.size()<MAX_POINTS) path.add(s);
            else path.set(MAX_POINTS-1,s);
        }
        int duration() { return (int)path.get(path.size()-1).ms(); }
        Action copy() {
            Action a = new Action(layer,upper,down,label);
            a.key=key;
            a.path.addAll(path);
            a.choices = choices.clone();
            a.beforeChoices = beforeChoices.clone();
            a.edits.addAll(edits);
            return a;
        }
    }

    boolean allowed, armed, game;
    void startSentence() {
        stop();
        game=allowed=armed=true;
        count=512; // Independent of snapshot preferences. Never roll over a sentence.
    }
    List<Action> sentence() {
        List<Action> result=new ArrayList<>();
        for (Action a:actions) result.add(a.copy());
        return result;
    }

    int count = 100;
    private final Deque<Action> actions = new ArrayDeque<>();
    private Action current, target;
    Action current() { return current; }
    void target(Action a) {
        target=armed && allowed ? a : null;
    }
    void edit(int before,int after,String insert) {
        change(new Edit(0,before,after,insert));
    }
    void move(int delta) { if (delta!=0) change(new Edit(delta,0,0,"")); }
    private void change(Edit e) {
        if (target!=null && target.edits.size()<MAX_POINTS) target.edits.add(e);
    }
    void strip(String[] words) {
        if (target!=null) target.choices=words;
    }
    int size() { return actions.size(); }
    void sync(Context context) {
        count=KeyboardSettings.bufferLength(context);
        if (allowed && KeyboardSettings.snapshots(context)) armed=true;
        else stop();
        while (actions.size()>count) actions.removeFirst();
    }
    void stop() { game=armed=false; actions.clear(); target=current=null; }
    void cancel() { current=null; }
    void start(Board board, boolean upper, long time,String[] visible) {
        if (armed && allowed) {
            current = new Action(board==Board.SYMBOLS ? 1 : board==Board.EXTRA ? 2 : 0,upper,time,"");
            current.beforeChoices=current.choices=visible;
        }
    }
    void point(float x,float y,long time) {
        if (current!=null) current.point(x,y,time-current.down);
    }
    Action finish(String label) {
        Action a=current;
        current=null;
        if (a==null || a.path.isEmpty()) return null;
        a.label=label;
        if (actions.size()==count) actions.removeFirst();
        actions.addLast(a);
        return a;
    }

    static File folder(Context c) { return new File(c.getNoBackupFilesDir(),"replays"); }
    // Copy on the UI thread only on explicit save. No editor IDs or surrounding context on disk.
    void save(Context c, Consumer<Runnable> afterInput, Runnable onSaved) {
        if (game || !armed || !allowed || size()==0) return;
        // Freeze membership at the tap. Let already queued recognition finish
        // before copying the outcomes, excluding any later keystrokes.
        List<Action> selected=new ArrayList<>(actions);
        afterInput.accept(() -> write(c.getApplicationContext(),selected,onSaved));
    }

    private static void write(Context app,List<Action> selected,Runnable onSaved) {
        List<Action> copy = new ArrayList<>();
        for (Action a : selected) copy.add(a.copy());
        long now=System.currentTimeMillis();
        IO.execute(() -> {
            File folder=folder(app);
            File tmp=null;
            boolean saved=false;
            try {
                if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException();
                tmp = File.createTempFile("snapshot", ".tmp",folder);
                try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(tmp)))) {
                    out.writeInt(2);
                    out.writeInt(copy.size());
                    for (Action a : copy) {
                        out.writeLong(a.down-copy.get(0).down);
                        out.writeInt(a.layer);
                        out.writeBoolean(a.upper);
                        out.writeUTF(a.label);
                        out.writeInt(a.choices.length);
                        for (String choice:a.choices) out.writeUTF(choice);
                        out.writeInt(a.beforeChoices.length);
                        for (String choice:a.beforeChoices) out.writeUTF(choice);
                        out.writeInt(a.edits.size());
                        for (Edit edit:a.edits) {
                            out.writeInt(edit.move());
                            out.writeInt(edit.before());
                            out.writeInt(edit.after());
                            out.writeUTF(edit.insert());
                        }
                        out.writeInt(a.path.size());
                        for (Sample p:a.path) {
                            out.writeFloat(p.x()); out.writeFloat(p.y()); out.writeLong(p.ms());
                        }
                    }
                }
                saved=tmp.renameTo(new File(folder,now+"-"+UUID.randomUUID()+".skr"));
            } catch (IOException ignored) {
                // Report failed saves without logging potentially sensitive input.
            } finally { if (!saved && tmp!=null) tmp.delete(); }
            String msg=saved ? "Saved "+copy.size()+" actions · Open Replays in Steady Keys" : "Couldn’t save snapshot";
            boolean success=saved;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (success) onSaved.run();
                Toast.makeText(app,msg,Toast.LENGTH_SHORT).show();
            });
        });
    }

    private static int bounded(DataInputStream in, int min, int max) throws IOException {
        int n=in.readInt();
        if (n<min || n>max) throw new IOException();
        return n;
    }

    static List<Action> read(File file) throws IOException {
        try (DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(file)))) {
            int version=bounded(in,1,2);
            int n=bounded(in,1,LIMIT);
            List<Action> actions=new ArrayList<>();
            for (int i=0;i<n;i++) {
                long down=in.readLong();
                Action a=new Action(bounded(in,0,2),in.readBoolean(),down,in.readUTF());
                a.choices=new String[bounded(in,0,3)];
                for (int j=0;j<a.choices.length;j++) a.choices[j]=in.readUTF();
                a.legacy=version==1;
                if (!a.legacy) {
                    a.beforeChoices=new String[bounded(in,0,3)];
                    for (int j=0;j<a.beforeChoices.length;j++) a.beforeChoices[j]=in.readUTF();
                    int edits=bounded(in,0,MAX_POINTS);
                    for (int j=0;j<edits;j++)
                        a.edits.add(new Edit(in.readInt(),bounded(in,0,1024),bounded(in,0,1024),in.readUTF()));
                }
                int count=bounded(in,1,MAX_POINTS);
                for (int j=0;j<count;j++) a.point(in.readFloat(),in.readFloat(),in.readLong());
                actions.add(a);
            }
            return actions;
        }
    }
}
