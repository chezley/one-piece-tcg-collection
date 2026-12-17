package com.chezley.onepiecetcg.ui.decks

import com.chezley.onepiecetcg.domain.Friends
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.Assert.assertEquals
import org.junit.Test

/** Friend QR codes (ticket #214). Same cases as web/src/components/FriendQr.test.ts and FriendQRTests.swift. */
class FriendQrTest {
    /** Reads a QR code back the way a camera would: [scale] pixels per module. */
    private fun read(text: String, scale: Int = 4): String {
        val matrix = friendQrMatrix(text)
        val w = matrix.width * scale
        val h = matrix.height * scale
        val pixels = IntArray(w * h) { i -> if (matrix.get(i % w / scale, i / w / scale)) 0xFF000000.toInt() else -1 }
        return QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(w, h, pixels)))).text
    }

    @Test fun `a friend QR code holds the invite link`() {
        assertEquals("https://logposedeck.com/friend/K7QM2XPA", read(Friends.inviteLink("K7QM2XPA")))
    }

    @Test fun `scanning a friend QR code gives the friend code`() {
        assertEquals("K7QM2XPA", Friends.parseCode(read(Friends.inviteLink("K7QM2XPA"))))
        assertEquals("K7QM2XPA", Friends.parseCode(read(Friends.inviteLink("K7QM2XPA", "https://optcg-develop.chezley-1997.workers.dev"))))
    }

    @Test fun `other QR codes give no friend code`() {
        assertEquals(null, Friends.parseCode(read("https://logposedeck.com/scan")))
        assertEquals(null, Friends.parseCode(read("WIFI:S:home;T:WPA;P:secret;;")))
    }
}
