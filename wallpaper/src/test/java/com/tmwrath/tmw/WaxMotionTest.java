package com.tmwrath.tmw;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.Random;
public class WaxMotionTest {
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
        if(m.blend==1f) {
            assertTrue(Math.abs(b[1])<.84f);
            mask|=1<<last;
            if(Math.abs(b[1]-start)>.03f) directions|=b[1]>start?1:2;
        }
    }
    assertTrue(count>8); assertTrue(Integer.bitCount(mask)>3); assertEquals(3,directions);
 }
}