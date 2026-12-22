package com.tmwrath.tmw;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.Random;
public class WaxMotionTest {
 @Test public void crestIsBriefButReadableAndNeverLocks() {
    WaxMotion m=new WaxMotion(new Random(59));
    int readable=0,peak=0,visits=0;
    for(int i=0;i<9000;i++) {
        m.advance(i/30f%60f,.5f,1f);
        if(m.blend>.90f) readable++;
        if(m.blend==1f) peak++;
        if(m.chosen<0 && readable>0) {
            assertTrue("held rigid for frames: "+peak,peak<=2);
            assertTrue("too brief",readable>=28);
            readable=peak=0; visits++;
        }
    }
    assertTrue(visits>3);
 }
 @Test public void morphTravelsWithDifferentDropsInBothDirections() {
    WaxMotion m = new WaxMotion(new Random(59));
    int mask=0, directions=0, count=0, last=-1;
    float start=0;
    for(int i=0;i<18000;i++) {
        m.advance(i/30f%60f, .5f, 1f);
        if(m.chosen<0) { last=-1; continue; }
        float[] b=m.blobs[m.chosen];
        if(last<0) {start=b[1]; last=m.chosen; count++;}
        assertEquals(last,m.chosen);
        if(m.blend>=.99f) { // Peak can fall between two sampled frames.
            assertTrue(Math.abs(b[1])<.84f);
            mask|=1<<last;
            if(Math.abs(b[1]-start)>.03f) directions|=b[1]>start?1:2;
        }
    }
    assertTrue(count>8); assertTrue(Integer.bitCount(mask)>3); assertEquals(3,directions);
 }
}