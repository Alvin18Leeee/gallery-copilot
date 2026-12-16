package app.gallerycopilot

import org.junit.Assert.*
import org.junit.Test

class PreviewTest {
    @Test fun portraitCoversPreview() {
        assertEquals(1350 to 1800, decodeSize(3000, 4000, 1200, 1800))
    }
    @Test fun landscapeUsesHeight() {
        assertEquals(2400 to 1800, decodeSize(4000, 3000, 1200, 1800))
    }
    @Test fun smallImagesAndPanoramasStayBounded() {
        assertEquals(500 to 400, decodeSize(500, 400, 1200, 1800))
        val (w,h) = decodeSize(60000, 6000, 1200, 1800)
        assertTrue(w <= 8192 && w*h <= 6010000)
    }
    private val ftyp = byteArrayOf(0,0,0,24) + "ftypisom".toByteArray()
    @Test fun standardMotionPhoto() {
        val header = """<x:xmpmeta><Container:Item Item:Length="256" Item:Semantic="GainMap"/>
            <Container:Item Item:Length="300" Item:Semantic="MotionPhoto"/></x:xmpmeta>"""
        assertEquals(Clip(700,300), motionClip(header,1000) {
            assertEquals(700L,it)
            ftyp
        })
    }
    @Test fun legacyPhoto() {
        assertEquals(Clip(800,200), motionClip("<x:xmpmeta GCamera:MicroVideoOffset='200'/>",1000) { ftyp })
    }
    @Test fun skipInvalidVideo() {
        val header = "<x:xmpmeta GCamera:MicroVideoOffset='200'/>"
        assertNull(motionClip(header,100) { error("out of bounds") })
        assertNull(motionClip(header,1000) { ByteArray(12) })
        assertNull(motionClip("ordinary image",1000) { error("unexpected read") })
    }
}
