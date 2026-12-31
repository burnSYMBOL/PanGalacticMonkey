package com.example.tvbrowser.core;

import android.content.Context;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.PathShape;

/**
 * The pictures on the buttons, as outlines on a square of 24 by 24. Android can read such outlines from files too,
 * but ten small files take three times as much room in the app as this does.
 */
public final class Icon {
    public static final String
            BACK = "M20,11H7.83l5.59,-5.59L12,4l-8,8 8,8 1.41,-1.41L7.83,13H20v-2z",
            CODE = "M9.4,16.6L4.8,12l4.6,-4.6L8,6l-6,6 6,6 1.4,-1.4zM14.6,16.6l4.6,-4.6-4.6,-4.6L16,6l6,6-6,6-1.4,-1.4z",
            CONTRAST = "M12,2c-5.5,0-10,4.5-10,10s4.5,10 10,10 10,-4.5 10,-10S17.5,2 12,2zM12,20V4c4.4,0 8,3.6 8,8s-3.6,8-8,8z",
            CURSOR = "M5,3l15,8-7,2 -3,7z",
            EXTENSION = "M20.5,11H19V7c0,-1.1-0.9,-2-2,-2h-4V3.5C13,2.12 11.88,1 10.5,1S8,2.12 8,3.5V5H4c-1.1,0-1.99,0.9-1.99,2v3.8H3.5c1.49,0 2.7,1.21 2.7,2.7s-1.21,2.7-2.7,2.7H2V20c0,1.1 0.9,2 2,2h3.8v-1.5c0,-1.49 1.21,-2.7 2.7,-2.7 1.49,0 2.7,1.21 2.7,2.7V22H17c1.1,0 2,-0.9 2,-2v-4h1.5c1.38,0 2.5,-1.12 2.5,-2.5S21.88,11 20.5,11z",
            FORWARD = "M12,4l-1.41,1.41L16.17,11H4v2h12.17l-5.58,5.59L12,20l8,-8z",
            HOME = "M10,20v-6h4v6h5v-8h3L12,3 2,12h3v8z",
            MENU = "M3,18h18v-2H3v2zM3,13h18v-2H3v2zM3,6v2h18V6H3z",
            RELOAD = "M17.65,6.35C16.2,4.9 14.21,4 12,4c-4.42,0-7.99,3.58-7.99,8s3.57,8 7.99,8c3.73,0 6.84,-2.55 7.73,-6h-2.08c-0.82,2.33-3.04,4-5.65,4-3.31,0-6,-2.69-6,-6s2.69,-6 6,-6c1.66,0 3.14,0.69 4.22,1.78L13,11h7V4l-2.35,2.35z",
            STAR = "M12,17.27L18.18,21l-1.64,-7.03L22,9.24l-7.19,-0.61L12,2 9.19,8.63 2,9.24l5.46,4.73L5.82,21z",
            STAR_OUTLINE = "M22,9.24l-7.19,-0.62L12,2 9.19,8.63 2,9.24l5.46,4.73L5.82,21 12,17.27 18.18,21l-1.63,-7.03L22,9.24zM12,15.4l-3.76,2.27 1,-4.28-3.32,-2.88 4.38,-0.38L12,6.1l1.71,4.04 4.38,0.38-3.32,2.88 1,4.28L12,15.4z",
            STOP = "M19,6.41L17.59,5 12,10.59 6.41,5 5,6.41 10.59,12 5,17.59 6.41,19 12,13.41 17.59,19 19,17.59 13.41,12z";

    private Icon() {}

    static Drawable of(Context c, String outline) {
        ShapeDrawable d = new ShapeDrawable(new PathShape(new Reader(outline).path(), 24, 24));
        d.setIntrinsicWidth(Ui.dp(c, 24));
        d.setIntrinsicHeight(Ui.dp(c, 24));
        return d;
    }

    /** Knows the letters used above: M, L, H, V, C, S and Z, and the small ones that count from the last point. */
    private static final class Reader {
        private final String s;
        private int at;

        Reader(String outline) { s = outline; }

        Path path() {
            Path p = new Path();
            float x = 0, y = 0, startX = 0, startY = 0, bendX = 0, bendY = 0;
            char letter = 'M';
            while (at < s.length()) {
                if (Character.isLetter(s.charAt(at))) letter = s.charAt(at++);
                float fromX = letter >= 'a' ? x : 0, fromY = letter >= 'a' ? y : 0;
                boolean curved = false;
                switch (letter) {
                    case 'Z': case 'z':
                        p.close();
                        x = startX;
                        y = startY;
                        break;
                    case 'M': case 'm':
                        p.moveTo(startX = x = fromX + number(), startY = y = fromY + number());
                        letter -= 1; // M becomes L: more points after the first are lines
                        break;
                    case 'H': case 'h':
                        p.lineTo(x = fromX + number(), y);
                        break;
                    case 'V': case 'v':
                        p.lineTo(x, y = fromY + number());
                        break;
                    case 'L': case 'l':
                        p.lineTo(x = fromX + number(), y = fromY + number());
                        break;
                    default: // C, or S, which goes on in the direction of the curve before it
                        boolean own = letter == 'C' || letter == 'c';
                        float ax = own ? fromX + number() : 2 * x - bendX, ay = own ? fromY + number() : 2 * y - bendY;
                        bendX = fromX + number();
                        bendY = fromY + number();
                        p.cubicTo(ax, ay, bendX, bendY, x = fromX + number(), y = fromY + number());
                        curved = true;
                }
                if (!curved) {
                    bendX = x;
                    bendY = y;
                }
            }
            return p;
        }

        private float number() {
            while (s.charAt(at) == ' ' || s.charAt(at) == ',') at++;
            int from = at++;
            while (at < s.length() && (Character.isDigit(s.charAt(at)) || s.charAt(at) == '.')) at++;
            return Float.parseFloat(s.substring(from, at));
        }
    }
}
