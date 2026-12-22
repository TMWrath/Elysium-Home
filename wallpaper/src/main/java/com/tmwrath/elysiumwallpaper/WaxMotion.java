package com.tmwrath.tmw;
import java.util.Random;

/** Short-axis units. Each parcel has its own convection period and sideways drift. */
final class WaxMotion {
    final float[][] blobs = new float[7][4];
    private final double[] phase = new double[7];
    private final double[] speed = new double[7];
    private final float[] radius = {.143f,.096f,.128f,.081f,.152f,.103f,.12f};
    private final Random random;
    private double time, next, began, duration;
    private float previous = -1;
    int chosen = -1;
    float blend, sweep;

    WaxMotion(Random random) {
        this.random=random;
        double offset=random.nextDouble()*6.28;
        for(int i=0;i<7;i++) {
            phase[i]=offset+i*2.4+random.nextDouble()*.35;
            speed[i]=.112+random.nextDouble()*.062;
        }
        next=2+random.nextDouble()*5;
    }
    private void position(int i,double t,float hx,float hy,float[] out) {
        double a=phase[i]+t*speed[i];
        double x=(i%3-1)*.46+.16*Math.sin(a*1.43+i)+.105*Math.sin(.213*t+i*4);
        out[0]=(float)x*hx;
        out[1]=(float)(hy*1.04*Math.cos(a));
        out[2]=radius[i];
        out[3]=(float)-Math.sin(a);
    }
    private final float[] probe=new float[4];
    private boolean clear(int i,float hx,float hy) {
        for(int k=1;k<=3;k++) {
            double t=time+duration*k*.25;
            position(i,t,hx,hy,probe);
            float x=probe[0],y=probe[1],r=radius[i]*1.46f;
            if(Math.abs(x)+r>hx || Math.abs(y)+r+.075f>hy) return false;
            for(int j=0;j<7;j++) if(i!=j) {
                position(j,t,hx,hy,probe);
                float dx=x-probe[0],dy=y-probe[1],gap=r+radius[j]*1.12f;
                if(dx*dx+dy*dy<gap*gap) return false;
            }
        }
        return true;
    }
    void advance(float stamp,float hx,float hy) {
        float dt=stamp-previous;
        if(dt < -30) dt+=60;
        if(previous>=0 && dt>0 && dt<1) time+=dt;
        previous=stamp;
        for(int i=0;i<7;i++) position(i,time,hx,hy,blobs[i]);
        if(chosen>=0 && time>=began+duration) {
            chosen=-1;
            next=time+4+random.nextDouble()*9;
        }
        // Random trials in visible time, never per frame. Reservoir-sample eligible parcels.
        if(chosen<0 && time>=next) {
            next=time+.7+random.nextDouble()*1.6;
            duration=4.3+random.nextDouble()*1.9;
            int n=0;
            for(int i=0;i<7;i++) if(clear(i,hx,hy) && random.nextInt(++n)==0) chosen=i;
            if(random.nextDouble()>.39) chosen=-1;
            began=time;
        }
        double u=chosen<0?0:(time-began)/duration;
        // Wide, continuously changing crest; opposite sweep on the way out.
        double wave=Math.sin(Math.PI*u);
        blend=(float)(wave*wave*(1.65-.65*wave*wave));
        sweep=(float)Math.sin(2*Math.PI*u);
    }
}