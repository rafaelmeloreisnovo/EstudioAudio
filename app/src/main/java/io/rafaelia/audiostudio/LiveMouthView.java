/* SPDX-License-Identifier: LicenseRef-RAFCODE-Research-Commercial-0.1 */
package io.rafaelia.audiostudio;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Procedural 3D lip-ring geometry projected onto Canvas, not a reconstruction of anatomy. */
final class LiveMouthView extends View {
    private static final int N=32;
    private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path=new Path();
    private final float[] outer=new float[2*N],inner=new float[2*N],back=new float[2*N];
    private float opening;
    LiveMouthView(Context c){super(c);setContentDescription("Boca 3D esquemática, não rastreamento facial");}
    void update(double rms){opening=(float)Math.min(1,Math.max(0,Double.isFinite(rms)?rms*4:0));invalidate();}
    private static void project(float[] out,int i,double x,double y,double z,float cx,float cy,float size){
        double yaw=.24,rx=x*Math.cos(yaw)+z*Math.sin(yaw),rz=z*Math.cos(yaw)-x*Math.sin(yaw);
        double perspective=3.5/(3.5-rz);
        out[2*i]=cx+(float)(size*rx*perspective);out[2*i+1]=cy+(float)(size*y*perspective);
    }
    private void polygon(Canvas c,float[] v,int color){
        path.reset();path.moveTo(v[0],v[1]);for(int i=1;i<N;i++)path.lineTo(v[2*i],v[2*i+1]);path.close();
        pen.setColor(color);c.drawPath(path,pen);
    }
    private void quad(Canvas c,float[] a,float[] b,int i,int color){
        int j=(i+1)%N;path.reset();path.moveTo(a[2*i],a[2*i+1]);path.lineTo(a[2*j],a[2*j+1]);
        path.lineTo(b[2*j],b[2*j+1]);path.lineTo(b[2*i],b[2*i+1]);path.close();pen.setColor(color);c.drawPath(path,pen);
    }
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);c.drawColor(Color.rgb(9,18,28));
        float cx=getWidth()/2f,cy=getHeight()/2f,size=Math.min(getWidth()*.32f,getHeight()*.64f);
        double aperture=.05+.34*opening;
        for(int i=0;i<N;i++){double a=2*Math.PI*i/N,cs=Math.cos(a),sn=Math.sin(a);
            project(outer,i,cs,(aperture+.13)*sn,.16+.05*Math.abs(sn),cx,cy,size);
            project(inner,i,.77*cs,aperture*sn,.25,cx,cy,size);
            project(back,i,.78*cs,(aperture+.02)*sn,-.18,cx,cy,size);}
        polygon(c,back,Color.rgb(34,11,23));polygon(c,inner,Color.rgb(25,8,18));
        for(int i=0;i<N;i++)quad(c,back,outer,i,Color.rgb(90,32,54));
        for(int i=0;i<N;i++){int light=(int)(26*(1-Math.sin(2*Math.PI*(i+.5)/N)));
            quad(c,outer,inner,i,Color.rgb(146+light,48+light/2,85+light/2));}
        polygon(c,inner,Color.rgb(25,8,18));
        pen.setColor(Color.WHITE);pen.setTextSize(12*getResources().getDisplayMetrics().scaledDensity);
        c.drawText("Boca 3D esquemática · envelope RMS",8,18*getResources().getDisplayMetrics().density,pen);
    }
}
