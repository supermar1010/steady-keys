package dev.steady.keys;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.view.*;
import android.widget.*;
import dev.steady.keys.core.ReplayText;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import java.io.*;
import java.text.DateFormat;
import java.util.*;
import static android.view.ViewGroup.LayoutParams.*;

/** Passive player. It never targets an editor or injects events. */
public final class ReplayActivity extends Activity {
    static void open(Context c) {
        Intent intent=new Intent(c,ReplayActivity.class);
        if (!(c instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(intent);
    }
    private int ink,muted,accent,surface,tint;
    private LinearLayout root;
    private KeysView keyboard;
    private List<ReplayLog.Action> actions=List.of();
    private TextView headline,detail,play,speed;
    private SeekBar scrub;
    private HorizontalScrollView history;
    private LinearLayout chips;
    private int highlighted,shown;
    private TextView accumulated;
    private ReplayText[] frames;
    private int[] starts;
    private int position,index,total;
    private boolean playing;
    private float rate=.5f;
    private long clock;
    private File selected;
    private final Runnable tick=new Runnable() {
        @Override public void run() {
            if (!playing) return;
            long now=SystemClock.uptimeMillis();
            display(position+Math.round((now-clock)*rate));
            clock=now;
            if (position==total) pause();
            else keyboard.postOnAnimation(this);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (Build.VERSION.SDK_INT>=33) setRecentsScreenshotEnabled(false);
        ink=getColor(R.color.key_ink);
        muted=getColor(R.color.key_secondary);
        accent=getColor(R.color.key_accent);
        tint=getColor(R.color.tint);
        surface=getColor(R.color.key_surface);
        root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setOnApplyWindowInsetsListener((view,insets) -> {
            var bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            view.setPadding(bars.left,bars.top,bars.right,bars.bottom);
            return insets;
        });
        setContentView(root);
        list();
        if (state!=null && state.containsKey("file")) {
            File file=new File(ReplayLog.folder(this),state.getString("file"));
            if (file.isFile()) { openFile(file); if(selected!=null) display(state.getInt("position")); }
        }
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (selected!=null) {
            out.putString("file",selected.getName());
            out.putInt("position",position);
        }
    }

    private int dp(int n) { return Math.round(n*getResources().getDisplayMetrics().density); }
    private LinearLayout row() {
        LinearLayout r=new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }
    private TextView text(String s,int size,int color,boolean bold) {
        TextView v=new TextView(this);
        v.setText(s);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setGravity(Gravity.CENTER_VERTICAL);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }
    private TextView control(String s,Runnable click) {
        TextView v=text(s,16,accent,true);
        v.setGravity(Gravity.CENTER);
        v.setOnClickListener(b -> click.run());
        GradientDrawable bg=new GradientDrawable();
        bg.setCornerRadius(dp(14));
        bg.setColor(tint);
        v.setBackground(bg);
        return v;
    }
    private void add(LinearLayout line,View view,float weight) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,MATCH_PARENT,weight);
        p.setMargins(dp(4),0,dp(4),0);
        line.addView(view,p);
    }
    private void header(String title,Runnable back) {
        LinearLayout top=row();
        top.setPadding(dp(12),dp(8),dp(14),dp(8));
        TextView arrow=control("‹",back);
        arrow.setContentDescription("Back");
        arrow.setTextSize(28);
        top.addView(arrow,dp(44),dp(44));
        TextView heading=text(title,21,ink,true);
        heading.setPadding(dp(10),0,0,0);
        add(top,heading,1);
        if (selected!=null) top.addView(control("Delete",this::delete),dp(76),dp(44));
        root.addView(top,MATCH_PARENT,dp(62));
    }
    private String date(File f) {
        return DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.MEDIUM).format(new Date(f.lastModified()));
    }
    private void list() {
        pause();
        selected=null;
        actions=List.of();
        frames=null;
        root.removeAllViews();
        header("Saved replays",this::finish);
        ScrollView scroll=new ScrollView(this);
        LinearLayout files=new LinearLayout(this);
        files.setOrientation(LinearLayout.VERTICAL);
        files.setPadding(dp(18),dp(12),dp(18),dp(18));
        scroll.addView(files,MATCH_PARENT,WRAP_CONTENT);
        root.addView(scroll,MATCH_PARENT,MATCH_PARENT);
        File[] entries=ReplayLog.folder(this).listFiles((dir,name)->name.endsWith(".skr"));
        if (entries==null || entries.length==0) {
            files.addView(text("No snapshots yet",21,ink,true));
            files.addView(text("From the keyboard gear, open Developer · Snapshots & replay and enable the snapshot buffer. Tap the red camera when something goes wrong.",16,muted,false));
            return;
        }
        Arrays.sort(entries,Comparator.comparingLong(File::lastModified).reversed());
        files.addView(text("Only on this device  ·  "+entries.length+" saved",15,muted,false));
        for (File f:entries) {
            TextView v=control(date(f)+"     ›",()->openFile(f));
            v.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            v.setPadding(dp(16),0,dp(8),0);
            v.setTextColor(ink);
            ((GradientDrawable)v.getBackground()).setColor(surface);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(MATCH_PARENT,dp(62));
            lp.topMargin=dp(10);
            files.addView(v,lp);
        }
    }
    private void delete() {
        pause();
        new AlertDialog.Builder(this).setTitle("Delete this snapshot?")
                .setMessage("This removes the saved input actions from this device.")
                .setNegativeButton("Cancel",null).setPositiveButton("Delete",(d,w)->{
                    if (selected.delete()) list();
                    else Toast.makeText(this,"Couldn’t delete snapshot",Toast.LENGTH_SHORT).show();
                }).show();
    }
    private void openFile(File f) {
        try { actions=ReplayLog.read(f); }
        catch(IOException ex) { Toast.makeText(this,"Couldn’t read snapshot",Toast.LENGTH_SHORT).show(); return; }
        selected=f;
        root.removeAllViews();
        header("Input replay",this::list);
        ScrollView scroll=new ScrollView(this);
        LinearLayout body=new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16),dp(12),dp(16),dp(10));
        root.addView(scroll,new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
        scroll.addView(body,MATCH_PARENT,WRAP_CONTENT);
        body.addView(text(date(f),14,muted,false));
        headline=text("",24,ink,true);
        headline.setPadding(0,dp(16),0,dp(4));
        body.addView(headline);
        detail=text("",15,muted,false);
        body.addView(detail);
        frames=new ReplayText[actions.size()+1];
        frames[0]=ReplayText.EMPTY;
        for (int i=0;i<actions.size();i++) {
            ReplayLog.Action a=actions.get(i);
            ReplayText t=frames[i];
            if (a.legacy) t=t.legacy(a.label);
            else for (var edit:a.edits) t=t.apply(edit);
            frames[i+1]=t;
        }
        shown=-1;
        accumulated=text("",20,ink,false);
        accumulated.setContentDescription("Text from recorded actions");
        accumulated.setMaxLines(2);
        accumulated.setPadding(dp(14),dp(6),dp(14),dp(6));
        GradientDrawable paper=new GradientDrawable();
        paper.setColor(surface);
        paper.setCornerRadius(dp(14));
        accumulated.setBackground(paper);
        LinearLayout.LayoutParams box=new LinearLayout.LayoutParams(MATCH_PARENT,dp(76));
        box.topMargin=dp(12);
        body.addView(accumulated,box);
        starts=new int[actions.size()];
        for (int i=1;i<actions.size();i++) {
            var prev=actions.get(i-1);
            long elapsed=actions.get(i).down-prev.down;
            starts[i]=starts[i-1]+Math.max(160,prev.duration()+(int)Math.min(750,Math.max(35,elapsed-prev.duration())));
        }
        total=starts[actions.size()-1]+Math.max(300,actions.get(actions.size()-1).duration());
        scrub=new SeekBar(this);
        scrub.setMax(total);
        scrub.setContentDescription("Replay timeline");
        scrub.setProgressTintList(ColorStateList.valueOf(accent));
        scrub.setThumbTintList(ColorStateList.valueOf(accent));
        scrub.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s,int ms,boolean user) { if(user) display(ms); }
            public void onStartTrackingTouch(SeekBar s) { pause(); }
            public void onStopTrackingTouch(SeekBar s) {}
        });
        body.addView(scrub,MATCH_PARENT,dp(54));
        LinearLayout controls=row();
        TextView prev=control("‹",()->jump(-1)), next=control("›",()->jump(1));
        prev.setContentDescription("Previous action"); next.setContentDescription("Next action");
        prev.setTextSize(25); next.setTextSize(25);
        add(controls,prev,1);
        play=control("Play",this::toggle);
        ((GradientDrawable)play.getBackground()).setColor(accent);
        play.setTextColor(getColor(R.color.on_accent));
        add(controls,play,2);
        add(controls,next,1);
        speed=control("0.5×",()->{
            rate=rate==.5f ? .25f : rate==.25f ? 1f : .5f;
            speed.setText(rate==1 ? "1×" : rate+"×");
        });
        add(controls,speed,1.5f);
        body.addView(controls,MATCH_PARENT,dp(50));
        TextView title=text("Recorded actions",16,ink,true);
        title.setPadding(0,dp(14),0,dp(8));
        body.addView(title);
        history=new HorizontalScrollView(this);
        history.setHorizontalScrollBarEnabled(false);
        chips=row();
        history.addView(chips,WRAP_CONTENT,MATCH_PARENT);
        body.addView(history,MATCH_PARENT,dp(48));
        for (int i=0;i<actions.size();i++) {
            int step=i;
            String label=actions.get(i).label;
            TextView chip=control(label.startsWith("Tap  ·  ") ? label.substring(8) : label,()->jump(step-index));
            chip.setMinWidth(dp(42));
            chip.setTextColor(ink);
            chip.setContentDescription("Action "+(i+1)+", "+label);
            chip.setPadding(dp(12),0,dp(12),0);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(WRAP_CONTENT,MATCH_PARENT);
            lp.rightMargin=dp(6);
            chips.addView(chip,lp);
        }
        highlighted=-1;
        TextView notes=text(actions.get(0).legacy ? "Older replay · Text is estimated. Only saved suggestions are shown." :
                "Text starts with the first recorded action. Tap an action to inspect it.",14,muted,false);
        notes.setPadding(0,dp(14),0,0);
        body.addView(notes);
        keyboard=new KeysView(this,null,false);
        root.addView(keyboard,MATCH_PARENT,WRAP_CONTENT);
        display(0);
    }

    private void display(int ms) {
        position=Math.max(0,Math.min(total,ms));
        index=0;
        while(index+1<starts.length && position>=starts[index+1]) index++;
        var a=actions.get(index);
        int elapsed=position-starts[index];
        if (index!=highlighted) {
            if (highlighted>=0) highlight(highlighted,false);
            highlight(index,true);
            highlighted=index;
            headline.setText(a.label);
            detail.setText(getString(R.string.action_detail,index+1,starts.length,a.duration()));
            history.post(() -> {
                View chip=chips.getChildAt(index);
                if (chip!=null) history.scrollTo(chip.getLeft()-(history.getWidth()-chip.getWidth())/2,0);
            });
        }
        int frame=index+(elapsed>=a.duration() ? 1 : 0);
        if (shown!=frame) {
            shown=frame;
            ReplayText t=frames[frame];
            int at=t.caret();
            SpannableString line=new SpannableString(t.text().substring(0,at)+"│"+t.text().substring(at));
            line.setSpan(new ForegroundColorSpan(accent),at,at+1,0);
            accumulated.setText(line);
            accumulated.post(() -> { if (shown==frame && frames!=null) accumulated.bringPointIntoView(at); });
        }
        scrub.setProgress(position);
        keyboard.replay(a,elapsed);
    }
    private void highlight(int i,boolean on) {
        TextView v=(TextView)chips.getChildAt(i);
        v.setTextColor(on ? getColor(R.color.on_accent) : ink);
        ((GradientDrawable)v.getBackground()).setColor(on ? accent : surface);
    }
    private void jump(int delta) {
        pause();
        int i=Math.max(0,Math.min(starts.length-1,index+delta));
        display(starts[i]+actions.get(i).duration());
    }
    private void toggle() {
        if (playing) { pause(); return; }
        if (position==total) display(0);
        playing=true;
        play.setText(R.string.pause);
        clock=SystemClock.uptimeMillis();
        keyboard.postOnAnimation(tick);
    }
    private void pause() {
        if (!playing) return;
        playing=false;
        keyboard.removeCallbacks(tick);
        play.setText(R.string.play);
    }
    @Override protected void onPause() { pause(); super.onPause(); }
    @Override public void onBackPressed() { if(selected==null) super.onBackPressed(); else list(); }
}
