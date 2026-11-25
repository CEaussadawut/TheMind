package com.themind.game.network

import com.themind.game.core.model.GameEvent
import com.themind.game.core.model.GamePhase
import com.themind.game.core.model.PlayerIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LanUtilitiesTest {

    // ------------------------------------------------------------------ Host address normalization

    @Test
    fun hostAddressAcceptsEveryCommonForm() {
        assertEquals(LanEndpoint("192.168.1.42", 8080), LanEndpoint.parse("192.168.1.42"))
        assertEquals(LanEndpoint("192.168.1.42", 8081), LanEndpoint.parse("192.168.1.42:8081"))
        assertEquals(LanEndpoint("192.168.1.42", 8080), LanEndpoint.parse("http://192.168.1.42:8080"))
        assertEquals(LanEndpoint("192.168.1.42", 8082), LanEndpoint.parse("  http://192.168.1.42:8082/?code=KIRA  "))
        assertEquals(LanEndpoint("192.168.1.42", 8080), LanEndpoint.parse("ws://192.168.1.42:8080/ws"))
        assertEquals(LanEndpoint("192.168.1.42", 9000), LanEndpoint.parse("192.168.1.42", defaultPort = 9000))
        assertEquals(LanEndpoint("10.0.0.7", 8080), LanEndpoint.parse("HTTP://10.0.0.7/"))
        assertEquals(LanEndpoint("fe80::1", 8080), LanEndpoint.parse("[fe80::1]:8080"))
        assertEquals(LanEndpoint("my-phone.local", 8080), LanEndpoint.parse("my-phone.local"))
        // Junk ports fall back to the default.
        assertEquals(LanEndpoint("192.168.1.42", 8080), LanEndpoint.parse("192.168.1.42:99999"))
        assertEquals("ws://192.168.1.42:8080/ws", LanEndpoint.parse("192.168.1.42").wsUrl)
        assertEquals("ws://[fe80::1]:8080/ws", LanEndpoint.parse("[fe80::1]").wsUrl)
    }

    @Test(expected = IllegalArgumentException::class)
    fun blankHostAddressIsRejected() {
        LanEndpoint.parse("   ")
    }

    @Test(expected = IllegalArgumentException::class)
    fun schemeOnlyHostAddressIsRejected() {
        LanEndpoint.parse("http://")
    }

    // ------------------------------------------------------------------ LAN IPv4 discovery

    @Test
    fun prefersWifiAndHotspotOverCellularAndVirtualLinks() {
        val c = LanAddressResolver::Candidate
        assertEquals(
            "192.168.1.42",
            LanAddressResolver.pickBest(
                listOf(c("rmnet_data0", "10.120.4.9"), c("wlan0", "192.168.1.42"), c("dummy0", "192.0.0.4"))
            )
        )
        assertEquals(
            "192.168.43.1",
            LanAddressResolver.pickBest(listOf(c("ccmni1", "10.33.2.1"), c("ap0", "192.168.43.1")))
        )
        assertEquals("10.0.0.15", LanAddressResolver.pickBest(listOf(c("tun0", "10.8.0.2"), c("swlan0", "10.0.0.15"))))
        assertEquals("172.20.10.2", LanAddressResolver.pickBest(listOf(c("wlan0", "172.20.10.2"), c("eth0", "8.8.4.4"))))
        // Link-local and loopback are never offered; offline falls back to loopback.
        assertEquals(LanAddressResolver.LOOPBACK, LanAddressResolver.pickBest(listOf(c("wlan0", "169.254.3.3"))))
        assertEquals(LanAddressResolver.LOOPBACK, LanAddressResolver.pickBest(emptyList()))
        assertTrue(LanAddressResolver.isRfc1918(intArrayOf(172, 16, 0, 1)))
        assertFalse(LanAddressResolver.isRfc1918(intArrayOf(172, 32, 0, 1)))
    }

    @Test
    fun resolveNeverThrowsAndReturnsIpv4() {
        val ip = LanAddressResolver.resolve()
        assertTrue(ip, Regex("""\d{1,3}(\.\d{1,3}){3}""").matches(ip))
    }

    // ------------------------------------------------------------------ Security guard

    @Test
    fun guardOnlyLetsAGuestActAsItself() {
        val me = "lan-aaaa1111"
        val other = "lan-bbbb2222"
        val ownIntents = listOf(
            PlayerIntent.SetTableTouch(me, true),
            PlayerIntent.PlayLowestCard(me),
            PlayerIntent.ProposeShuriken(me),
            PlayerIntent.VoteShuriken(me, true),
            PlayerIntent.AcknowledgeOverlay(me),
            PlayerIntent.UpdatePlayerName(me, "Nova")
        )
        for (intent in ownIntents) {
            assertTrue(intent.toString(), GuestIntentGuard.check(intent, me, GamePhase.PLAYING) is GuestIntentGuard.Verdict.Accept)
        }
        val impersonations = listOf(
            PlayerIntent.SetTableTouch(other, true),
            PlayerIntent.SetFocusTension(other, 1f),
            PlayerIntent.PlayLowestCard(other),
            PlayerIntent.ProposeShuriken(other),
            PlayerIntent.VoteShuriken(other, false),
            PlayerIntent.AcknowledgeOverlay(other),
            PlayerIntent.UpdatePlayerName(other, "Pwned"),
            PlayerIntent.RestartGame(other)
        )
        for (intent in impersonations) {
            assertTrue(intent.toString(), GuestIntentGuard.check(intent, me, GamePhase.DEFEAT) is GuestIntentGuard.Verdict.Reject)
        }
        val hostOnly = listOf(
            PlayerIntent.StartGame(me),
            PlayerIntent.RemovePlayer(other),
            PlayerIntent.SetBlindMode(true),
            PlayerIntent.JoinPlayer("lan-new", "Bot", isAi = true)
        )
        for (intent in hostOnly) {
            assertTrue(intent.toString(), GuestIntentGuard.check(intent, me, GamePhase.LOBBY) is GuestIntentGuard.Verdict.Reject)
        }
    }

    @Test
    fun endOfGameIntentsOnlyWorkOnTheirScreens() {
        val me = "lan-1"
        fun accepted(intent: PlayerIntent, phase: GamePhase) =
            GuestIntentGuard.check(intent, me, phase) is GuestIntentGuard.Verdict.Accept
        assertTrue(accepted(PlayerIntent.ContinueIntoBlindMode(me), GamePhase.VICTORY))
        assertFalse(accepted(PlayerIntent.ContinueIntoBlindMode(me), GamePhase.DEFEAT))
        assertTrue(accepted(PlayerIntent.RestartGame(me), GamePhase.DEFEAT))
        assertTrue(accepted(PlayerIntent.ReturnToLobby(me), GamePhase.VICTORY))
        assertFalse(accepted(PlayerIntent.RestartGame(me), GamePhase.PLAYING))
        assertFalse(accepted(PlayerIntent.ReturnToLobby(me), GamePhase.MISTAKE_REVEAL))
    }

    @Test
    fun guardSanitizesTensionAndNames() {
        val me = "lan-1"
        val tension = GuestIntentGuard.check(PlayerIntent.SetFocusTension(me, Float.NaN), me, GamePhase.PLAYING)
        assertEquals(PlayerIntent.SetFocusTension(me, 0f), (tension as GuestIntentGuard.Verdict.Accept).intent)
        val high = GuestIntentGuard.check(PlayerIntent.SetFocusTension(me, 7f), me, GamePhase.PLAYING)
        assertEquals(PlayerIntent.SetFocusTension(me, 1f), (high as GuestIntentGuard.Verdict.Accept).intent)
        val blank = GuestIntentGuard.check(PlayerIntent.UpdatePlayerName(me, " \n\t "), me, GamePhase.LOBBY)
        assertTrue(blank is GuestIntentGuard.Verdict.Reject)

        assertEquals("Guest", PlayerNames.sanitize(null))
        assertEquals("Guest", PlayerNames.sanitize("   "))
        assertEquals("Nova Star", PlayerNames.sanitize("  Nova \n\t Star "))
        assertEquals("bNova/b", PlayerNames.sanitize("<b>Nova</b>"))
        assertEquals("scriptalert(1)/scrip", PlayerNames.sanitize("<script>alert(1)</script>"))
        assertEquals(PlayerNames.MAX_LENGTH, PlayerNames.sanitize("x".repeat(64)).length)
        val emoji = PlayerNames.sanitize("a".repeat(19) + "🐇")
        assertFalse(Character.isHighSurrogate(emoji.last()))
    }

    @Test
    fun faceDownCardValuesOnlyReachTheirOwner() {
        val faceDown = GameEvent.CardPlayed(73, "lan-1", "Nova", wasFaceDown = true)
        assertEquals(73, (WirePrivacy.eventFor("lan-1", faceDown) as GameEvent.CardPlayed).value)
        assertEquals(0, (WirePrivacy.eventFor("lan-2", faceDown) as GameEvent.CardPlayed).value)
        val faceUp = GameEvent.CardPlayed(73, "lan-1", "Nova", wasFaceDown = false)
        assertEquals(faceUp, WirePrivacy.eventFor("lan-2", faceUp))
        val other = GameEvent.LevelCleared(1, com.themind.game.core.model.LevelReward.NONE)
        assertEquals(other, WirePrivacy.eventFor("lan-2", other))
    }

    // ------------------------------------------------------------------ Static assets

    @Test
    fun artNamesAreSanitized() {
        assertEquals("art_card_back.jpg", WebAssets.sanitizeArtName("art_card_back.jpg"))
        assertNull(WebAssets.sanitizeArtName("../app.js"))
        assertNull(WebAssets.sanitizeArtName("..%2Fapp.js"))
        assertNull(WebAssets.sanitizeArtName("sub/dir.jpg"))
        assertNull(WebAssets.sanitizeArtName("evil\\..\\x.jpg"))
        assertNull(WebAssets.sanitizeArtName("notes.txt"))
        assertNull(WebAssets.sanitizeArtName(""))
        assertNull(WebAssets.sanitizeArtName(null))
    }

    @Test
    fun webCompanionReferencesOnlyBundledArt() {
        val root = FileWebAssetSource.root
        val html = File(root, "index.html").readText()
        val css = File(root, "style.css").readText()
        val js = File(root, "app.js").readText()
        assertTrue(html.contains("/style.css") && html.contains("/app.js"))
        assertTrue(html.contains("viewport-fit=cover"))
        val referenced = Regex("""/art/([A-Za-z0-9_]+\.jpg)""").findAll(html + css + js).map { it.groupValues[1] }.toSet()
        assertEquals(LanProtocolTest.ART_FILES.toSet(), referenced)
        for (art in referenced) assertTrue(art, File(root, "art/$art").isFile)
        // Zero-dependency: no CDN or remote resources.
        for (text in listOf(html, css, js)) {
            assertFalse(Regex("""(src|href)=["']https?://""").containsMatchIn(text))
            assertFalse(Regex("""url\(["']?https?://""").containsMatchIn(text))
        }
    }

    // ------------------------------------------------------------------ QR code

    @Test
    fun qrMatrixIsSquareWithQuietZone() {
        val matrix = QrCodeRenderer.encodeMatrix("http://192.168.1.42:8080/?code=KIRA", 512)
        assertNotNull(matrix)
        matrix!!
        assertEquals(512, matrix.width)
        assertEquals(512, matrix.height)
        // Top-left corner (quiet zone) is white; the finder pattern below it is dark.
        assertFalse(matrix[0, 0])
        val pixels = QrCodeRenderer.toPixels(matrix)
        assertEquals(512 * 512, pixels.size)
        assertTrue(pixels.all { it == QrCodeRenderer.MODULE_COLOR || it == QrCodeRenderer.BACKGROUND_COLOR })
        assertTrue(pixels.count { it == QrCodeRenderer.MODULE_COLOR } > 512 * 20)
        assertNull(QrCodeRenderer.encodeMatrix("", 512))
    }
}
