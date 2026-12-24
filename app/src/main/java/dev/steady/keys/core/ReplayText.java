package dev.steady.keys.core;

/** Apply only the keyboard's own edits. A truncated recording starts with an empty field. */
public record ReplayText(String text, int caret) {
    public static final ReplayText EMPTY = new ReplayText("",0);
    public record Edit(int move, int before, int after, String insert) {}

    public ReplayText apply(Edit edit) {
        int pos=Math.max(0,Math.min(text.length(),caret+edit.move));
        int from=Math.max(0,pos-edit.before), to=Math.min(text.length(),pos+edit.after);
        if (from>0 && from<text.length() && Character.isLowSurrogate(text.charAt(from))) from--;
        if (to<text.length() && Character.isLowSurrogate(text.charAt(to))) to++;
        return new ReplayText(text.substring(0,from)+edit.insert+text.substring(to),from+edit.insert.length());
    }

    /** Older snapshots have labels but no edit stream. Recover only identifiable actions. */
    public ReplayText legacy(String label) {
        String left=text.substring(0,caret);
        int arrow=label.indexOf(" → ");
        int split=label.indexOf("  ·  ");
        String value=split<0 ? "" : label.substring(split+5);
        if (arrow>=0) return apply(new Edit(0,arrow,0,label.substring(arrow+3)+" "));
        return switch (split<0 ? label : label.substring(0,split)) {
            case "Tap","Hold" -> apply(new Edit(0,0,0,value));
            case "Space" -> apply(new Edit(0,0,0," "));
            case "Return" -> apply(new Edit(0,0,0,"\n"));
            case "Swipe" -> value.equals("No match") ? this : apply(new Edit(0,0,0,
                    TextEdits.prefix(new EditorContext(text,0,caret,caret))+value));
            case "Pick" -> apply(new Edit(0, left.endsWith(" ") ? 0 : caret-TextEdits.wordStart(left),0,value));
            case "Backspace" -> apply(new Edit(0,1,0,""));
            case "Delete words" -> apply(new Edit(0,caret-TextEdits.wordStart(left),0,""));
            default -> this;
        };
    }
}
