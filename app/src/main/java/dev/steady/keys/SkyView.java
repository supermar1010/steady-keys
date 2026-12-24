package dev.steady.keys;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.*;
import android.view.View;

/** A balloon follows the route between two mountain ridges. */
@SuppressLint("ViewConstructor")
final class SkyView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final LinearGradient sky = new LinearGradient(0,0,0,165, new int[]{
            0xff81cef1, 0xffffe1b2, 0xfff9b996}, null, Shader.TileMode.CLAMP);
    private float progress;
    private ValueAnimator motion;

    SkyView(Context context) { super(context); }

    void fly(float target, boolean animate) {
        if (motion != null) motion.cancel();
        if (!animate) { progress = target; invalidate(); return; }
        motion = ValueAnimator.ofFloat(progress, target);
        motion.setDuration(280);
        motion.addUpdateListener(a -> { progress = (float)a.getAnimatedValue(); invalidate(); });
        motion.start();
    }

    private void cloud(Canvas c, float x, float y, float k) {
        c.save();
        c.translate(x,y);
        c.scale(k,k);
        paint.setColor(0xfffdf6e5);
        c.drawRoundRect(-24,-5,26,6,6,6,paint);
        c.drawCircle(-7,-6,10,paint);
        c.drawCircle(6,-3,8,paint);
        c.restore();
    }

    private void ridge(Canvas c, int color, float... coords) {
        paint.setColor(color);
        path.rewind();
        path.moveTo(0,180);
        for (int i=0; i<coords.length; i+=2) path.lineTo(coords[i],coords[i+1]);
        path.lineTo(400,180);
        path.close();
        c.drawPath(path,paint);
    }

    private float y(float t) { return 93 - 23*(float)Math.sin(3.14159*t) + 7*(float)Math.sin(t*6.283); }

    @Override protected void onDraw(Canvas c) {
        c.save();
        c.scale(getWidth()/400f, getHeight()/180f);
        paint.setShader(sky);
        c.drawRect(0,0,400,180,paint);
        paint.setShader(null);
        float aspect = getHeight() * 400f / (180 * getWidth());
        c.save();
        c.translate(302,51);
        c.scale(aspect,1);
        paint.setColor(0x55fff5ce);
        c.drawCircle(0,0,35,paint);
        paint.setColor(0xfffff4c9);
        c.drawCircle(0,0,26,paint);
        c.restore();
        cloud(c,106,41,.87f); cloud(c,264,61,.62f); cloud(c,362,27,.56f);
        ridge(c,0xff9090bd,0,92,43,112,92,81,161,127,214,92,270,123,324,93,400,115);
        ridge(c,0xff666ba0,0,122,60,91,126,135,173,123,234,142,305,112,359,131,400,83);
        ridge(c,0xff3b577e,0,113,62,149,138,144,185,157,262,139,329,153,400,111);
        ridge(c,0xff1c415d,0,132,62,162,137,170,242,150,312,167,400,142);
        for (int i=0;i<61;i++) {
            float t=i/60f;
            paint.setColor(t<=progress?0xff157366:0xff524672);
            c.drawCircle(42+t*316,y(t)+22, i%10==0?3.5f:1.25f,paint);
            if (i%10==0) {
                paint.setColor(0xfffbf6de);
                c.drawCircle(42+t*316,y(t)+22,1.6f,paint);
            }
        }
        // Compensate for the short header so the balloon keeps its proportions.
        c.translate(42+316*progress,y(progress)-6);
        c.scale(Math.min(1f,aspect),1);
        paint.setColor(0xff523457);
        paint.setStrokeWidth(1.4f);
        c.drawLine(-9,-4,-6,12,paint); c.drawLine(9,-4,6,12,paint);
        c.drawRoundRect(-7,9,7,19,3,3,paint);
        paint.setColor(0xffffb358); c.drawRect(-7,10,7,13,paint);
        paint.setColor(0xffcd3650);
        path.rewind();
        path.moveTo(-8,0); path.cubicTo(-15,-12,-30,-21,-29,-37);
        path.cubicTo(-28,-74,28,-74,29,-37);
        path.cubicTo(30,-21,15,-12,8,0); path.close();
        c.drawPath(path,paint);
        paint.setColor(0xffffefd2);
        path.rewind(); path.moveTo(-5,0); path.cubicTo(-11,-20,-31,-48,0,-64);
        path.cubicTo(31,-48,11,-20,5,0); path.close(); c.drawPath(path,paint);
        paint.setColor(0xfffa6652);
        path.rewind(); path.moveTo(-2,0); path.cubicTo(-6,-30,-10,-39,0,-64);
        path.cubicTo(10,-39,6,-30,2,0); path.close(); c.drawPath(path,paint);
        c.restore();
    }
}
