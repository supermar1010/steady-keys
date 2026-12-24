package dev.steady.keys;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.*;
import android.view.View;

/** A small illustrated crossing. The boat travels one step per word. */
@SuppressLint("ViewConstructor")
final class SeaView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape = new Path();
    private ValueAnimator motion;
    private float progress;

    SeaView(Context c) { super(c); }

    void sail(float to, boolean animate) {
        if (motion != null) motion.cancel();
        if (!animate) {
            progress = to;
            invalidate();
            return;
        }
        motion = ValueAnimator.ofFloat(progress, to);
        motion.setDuration(300);
        motion.addUpdateListener(a -> {
            progress = (float) a.getAnimatedValue();
            invalidate();
        });
        motion.start();
    }

    private void polygon(Canvas c, int color, float... xy) {
        p.setColor(color);
        shape.rewind();
        shape.moveTo(xy[0], xy[1]);
        for (int i = 2; i < xy.length; i += 2) shape.lineTo(xy[i], xy[i+1]);
        shape.close();
        c.drawPath(shape, p);
    }

    private int tint(int a, int b) {
        return Color.rgb(Math.round(Color.red(a) + (Color.red(b) - Color.red(a))*progress),
                Math.round(Color.green(a) + (Color.green(b) - Color.green(a))*progress),
                Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a))*progress));
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        c.save();
        c.scale(getWidth() / 400f, getHeight() / 185f);
        int dark = 0xff172658, foam = 0xff89eee2;
        p.setShader(new LinearGradient(0, 0, 0, 130,
                tint(0xff111944, 0xff6751ab), tint(0xff7463bf, 0xffffb27e), Shader.TileMode.CLAMP));
        c.drawRect(0, 0, 400, 130, p);
        p.setShader(null);
        p.setColor(0xfffff4ca);
        c.drawCircle(270, 40 + 44 * progress, 19, p);
        for (int i = 0; i < 36; i++) {
            float x = (41 + 137*i) % 399, y = 8 + (i * 53 % 78);
            p.setColor(i < 36*progress ? 0xffffe69e : 0x99e6eaff);
            c.drawCircle(x, y, i < 36*progress ? 1.65f : .85f, p);
        }
        polygon(c, 0xff484785, 0,105, 50,83, 99,109, 151,90, 191,109, 238,94, 301,111, 400,85, 400,130, 0,130);
        polygon(c, dark, 0,76, 37,88, 64,110, 114,122, 132,128, 0,128);
        polygon(c, dark, 280,125, 312,106, 337,106, 368,91, 400,81, 400,130, 280,130);
        polygon(c, 0x35ffefa8, 335,66, 180,88, 177,108, 335,70);
        polygon(c, 0xffffe9cf, 326,109, 330,73, 340,73, 344,109);
        polygon(c, 0xffed6a62, 328,91, 329,82, 341,82, 342,91);
        polygon(c, dark, 324,65, 335,54, 346,65);
        p.setColor(0xffffd070);
        c.drawRect(329,65,341,73,p);
        p.setColor(dark);
        c.drawRect(326,72,344,76,p);
        p.setShader(new LinearGradient(0,124,0,185,tint(0xff447caf,0xff58b4bb),0xff193365,Shader.TileMode.CLAMP));
        c.drawRect(0,124,400,185,p);
        p.setShader(null);
        p.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < 58; i++) {
            int x = (59*i + 3) % 400, y = 128 + 7*i % 55;
            p.setColor(Math.abs(x-270) < 14 ? 0xafffe6ae : 0x709de6f0);
            p.setStrokeWidth(1.2f);
            c.drawLine(x,y,x+5+i%15,y,p);
        }
        float boat = 43 + 306 * progress;
        p.setColor(foam);
        p.setStrokeWidth(2.4f);
        c.drawLine(14,153,boat,153,p);
        c.translate(boat,150);
        polygon(c,0xffffefe2,-24,-8,25,-8,15,2,-15,2);
        polygon(c,0xfff36d58,-20,-4,21,-4,15,2,-15,2);
        polygon(c,0xfff5fbff,-2,-11,-2,-50,-21,-11);
        polygon(c,0xffffc05c,1,-11,1,-43,21,-11);
        polygon(c,0xfffb7974,-2,-51,-14,-47,-2,-44);
        c.restore();
    }
}
