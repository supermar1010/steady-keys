package dev.steady.keys;

import dev.steady.keys.core.Board;
import dev.steady.keys.core.TapRoutes;
import java.util.List;
import org.json.*;

/** A segment starts when the game opens or resumes. All times are relative to its first tap. */
record TapCapture(String text, int caret, String previous, Segment current) {
    record Segment(float columnPx, float rowPx, int strength, List<ReplayLog.Action> actions) {
        JSONObject json() throws JSONException {
            JSONArray events=new JSONArray();
            for (ReplayLog.Action a : actions) {
                JSONArray points=new JSONArray(), edits=new JSONArray();
                for (var p:a.path) points.put(new JSONArray().put(p.x()).put(p.y()).put(p.ms()));
                for (var e:a.edits) edits.put(new JSONObject().put("move",e.move()).put("before",e.before())
                        .put("after",e.after()).put("insert",e.insert()));
                events.put(new JSONObject().put("down",a.down-actions.get(0).down)
                        .put("layer",a.layer).put("upper",a.upper).put("key",a.key)
                        .put("result",a.label).put("points",points).put("edits",edits)
                        .put("beforeChoices",new JSONArray(a.beforeChoices)).put("choices",new JSONArray(a.choices)));
            }
            return new JSONObject().put("columnPx",columnPx).put("rowPx",rowPx)
                    .put("decoderVersion",BuildConfig.VERSION_NAME).put("strength",strength).put("actions",events);
        }
    }

    JSONObject json(String target) throws JSONException {
        JSONArray segments=new JSONArray(previous);
        if (!current.actions.isEmpty()) segments.put(current.json());
        return new JSONObject().put("decoderVersion",BuildConfig.VERSION_NAME).put("layout",Board.LAYOUT)
                .put("target",target).put("sentence",target).put("typed",text).put("caret",caret)
                .put("distance",TapRoutes.distance(target,text)).put("skipped",false).put("segments",segments);
    }
}
