/* SPDX-License-Identifier: LicenseRef-RAFCODE-Research-Commercial-0.1 */
package io.rafaelia.audiostudio;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** Shaded 2.5D mouth metaphor driven only by digital envelope; not lip tracking. */
final class LiveMouthView extends View {
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval=new RectF();
    private float opening;
    LiveMouthView(Context c){super(c);setContentDescription("Metáfora visual da boca, não rastreamento facial");}
    void update(double rms){opening=(float)Math.min(1,Math.max(0,Double.isFinite(rms)?rms*4:0));invalidate();}
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);c.drawColor(Color.rgb(9,18,28));
        float x=getWidth()/2f,y=getHeight()/2f,w=Math.min(getWidth()*.31f,getHeight()*.60f),h=w*(.10f+.42f*opening);
        for(int layer=10;layer>=0;layer--){float d=layer*w*.012f;
            p.setColor(Color.rgb(130+layer*8,42+layer*3,72+layer*5));
            oval.set(x-w-d,y-h-d*.5f,x+w+d,y+h+d*.5f);c.drawOval(oval,p);}
        p.setColor(Color.rgb(38,9,23));oval.set(x-w*.78f,y-h*.72f,x+w*.78f,y+h*.72f);c.drawOval(oval,p);
        p.setColor(Color.rgb(242,157,174));oval.set(x-w*.61f,y-h*.87f,x+w*.61f,y-h*.64f);c.drawOval(oval,p);
        p.setColor(Color.WHITE);p.setTextSize(12*getResources().getDisplayMetrics().scaledDensity);
        c.drawText("Boca 2.5D · envelope RMS digital",8,18*getResources().getDisplayMetrics().density,p);
    }
}
