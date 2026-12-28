package com.vaultx.app

import com.vaultx.app.passwords.passkeys.PasskeyProviderSupport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class Batch3PasskeyUiDocsTests {

    private fun repoFile(relativePath: String): File {
        val direct = File(relativePath)
        if (direct.exists()) return direct
        val fromModule = File("..", relativePath)
        assertTrue("Missing file: $relativePath", fromModule.exists())
        return fromModule
    }

    private fun relativeLuminance(rgbHex: Long): Double {
        fun channel(shift: Int): Double {
            val srgb = ((rgbHex shr shift) and 0xFFL) / 255.0
            return if (srgb <= 0.03928) srgb / 12.92 else ((srgb + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }

    private fun contrastRatio(fgHex: Long, bgHex: Long): Double {
        val l1 = relativeLuminance(fgHex)
        val l2 = relativeLuminance(bgHex)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    private fun extractColorHex(block: String, key: String): Long {
        val regex = Regex("""\b$key\s*=\s*Color\(0xFF([0-9A-Fa-f]{6})\)""")
        val match = regex.find(block) ?: error("Color token '$key' not found")
        return match.groupValues[1].toLong(16)
    }

    @Test
    fun masterPasswordErrorFormatsLockoutAndGenericMessages() {
        assertEquals(
            "Incorrect master password.",
            PasskeyProviderSupport.formatMasterPasswordError(hasVault = true, remainingLockoutMs = 0L)
        )
        assertEquals(
            "Use at least 8 characters.",
            PasskeyProviderSupport.formatMasterPasswordError(hasVault = false, remainingLockoutMs = 0L)
        )
        assertEquals(
            "Too many attempts. Try again in 1s.",
            PasskeyProviderSupport.formatMasterPasswordError(hasVault = true, remainingLockoutMs = 1L)
        )
        assertEquals(
            "Too many attempts. Try again in 1s.",
            PasskeyProviderSupport.formatMasterPasswordError(hasVault = true, remainingLockoutMs = 1_000L)
        )
        assertEquals(
            "Too many attempts. Try again in 2s.",
            PasskeyProviderSupport.formatMasterPasswordError(hasVault = true, remainingLockoutMs = 1_001L)
        )
        assertEquals(
            "Too many attempts. Try again in 30s.",
            PasskeyProviderSupport.formatMasterPasswordError(hasVault = true, remainingLockoutMs = 30_000L)
        )
    }

    @Test
    fun themeContrastPairsMeetWcagAa() {
        val theme = repoFile("app/src/main/java/com/vaultx/app/ui/Theme.kt").readText()
        val darkBlock = theme.substringAfter("private val DarkPalette").substringBefore("private val LightPalette")
        val lightBlock = theme.substringAfter("private val LightPalette").substringBefore("val LocalVaultXPalette")
        val darkSchemeBlock = theme.substringAfter("private val VaultXDarkScheme").substringBefore("private val VaultXLightScheme")

        val darkSurface = extractColorHex(darkBlock, "surface")
        val darkCardElevated = extractColorHex(darkBlock, "cardElevated")
        val darkTextTertiary = extractColorHex(darkBlock, "textTertiary")
        val darkAccentViolet = extractColorHex(darkBlock, "accentViolet")
        assertTrue(darkSchemeBlock.contains("primary = DarkPalette.accentVioletSolid"))
        val darkSchemePrimary = extractColorHex(darkBlock, "accentVioletSolid")

        assertTrue(contrastRatio(darkTextTertiary, darkSurface) >= 4.5)
        assertTrue(contrastRatio(darkTextTertiary, darkCardElevated) >= 4.5)
        assertTrue(contrastRatio(darkAccentViolet, darkCardElevated) >= 4.5)
        assertTrue(contrastRatio(0xFFFFFFL, darkSchemePrimary) >= 4.5)

        val lightBg = extractColorHex(lightBlock, "background")
        val lightSurface = extractColorHex(lightBlock, "surface")
        val lightCardElevated = extractColorHex(lightBlock, "cardElevated")
        val lightTextTertiary = extractColorHex(lightBlock, "textTertiary")
        val lightAccentMint = extractColorHex(lightBlock, "accentMint")
        val lightAccentAmber = extractColorHex(lightBlock, "accentAmber")

        assertTrue(contrastRatio(lightTextTertiary, lightSurface) >= 4.5)
        assertTrue(contrastRatio(lightTextTertiary, lightBg) >= 4.5)
        assertTrue(contrastRatio(lightTextTertiary, lightCardElevated) >= 4.5)
        assertTrue(contrastRatio(0xFFFFFFL, lightAccentMint) >= 4.5)
        assertTrue(contrastRatio(lightAccentAmber, lightSurface) >= 4.5)
        assertTrue(contrastRatio(lightAccentAmber, lightCardElevated) >= 4.5)
    }

    @Test
    fun passkeyCredentialActivityUsesEffectsAndRendersPasswordErrors() {
        val src = repoFile("app/src/main/java/com/vaultx/app/passwords/passkeys/PasskeyCredentialActivity.kt").readText()
        val createFlow = src.substringAfter("private fun HandleCreateFlow").substringBefore("private fun HandleGetFlow")
        val getFlow = src.substringAfter("private fun HandleGetFlow").substringBefore("private suspend fun createAndStorePasskey")

        assertFalse("HandleCreateFlow must not invoke finishCreateError during composition", createFlow.contains("finishCreateError("))
        val getDirectCalls = getFlow.lines().filter { it.contains("finishGetError(") }
        assertEquals("Only the explicit Close onClick callback may call finishGetError directly", 1, getDirectCalls.size)
        assertTrue(getDirectCalls.single().trim().startsWith("onClick = { finishGetError("))
        assertTrue(createFlow.contains("FinishCreateErrorEffect("))
        assertTrue(getFlow.contains("FinishGetErrorEffect("))
        assertTrue(src.contains("private fun FinishCreateErrorEffect("))
        assertTrue(src.contains("private fun FinishGetErrorEffect("))
        assertTrue(src.contains("LaunchedEffect(Unit)"))

        val createPasswordBlock = createFlow.substringAfter("is CreatePasswordRequest ->").substringBefore("else ->")
        assertTrue("CreatePasswordRequest card must render uiError", createPasswordBlock.contains("uiError?.let"))
        assertTrue(createFlow.contains("PasskeyProviderSupport.formatMasterPasswordError("))
        assertTrue(getFlow.contains("PasskeyProviderSupport.formatMasterPasswordError("))
    }

    @Test
    fun backupAutoBackupCopyIsHonestAboutMissingScheduler() {
        val src = repoFile("app/src/main/java/com/vaultx/app/backup/BackupScreen.kt").readText()
        val row = src.substringAfter("title = \"Auto-backup preference\"").substringBefore("VaultSwitch(")
        assertTrue(row.contains("scheduled background backups are not yet enabled"))
    }

    @Test
    fun walletSwatchesAndHeaderMeetTouchTargetAndSemanticsChecks() {
        val wallet = repoFile("app/src/main/java/com/vaultx/app/wallet/WalletScreen.kt").readText()
        val swatchBlock = wallet.substringAfter("WalletCardPalettes.forEachIndexed").substringBefore("error?.let")
        assertTrue(swatchBlock.contains(".size(48.dp)"))
        assertTrue(swatchBlock.contains("Role.RadioButton"))
        assertTrue(swatchBlock.contains("contentDescription = \"Card color: \$colorName\""))
        assertTrue(swatchBlock.contains("selected = isSelected"))

        val ds = repoFile("app/src/main/java/com/vaultx/app/ui/VaultDesignSystem.kt").readText()
        val header = ds.substringAfter("if (backLabel != null || trailing != null)").substringBefore("Text(")
        assertFalse(header.contains(".height(36.dp)"))
        assertTrue(header.contains(".heightIn(min = 48.dp)"))
    }

    @Test
    fun exifInterfaceDeclaredExplicitlyAndPrivacyPolicyMatchesVersion() {
        val gradle = repoFile("app/build.gradle.kts").readText()
        assertTrue(gradle.contains("implementation(\"androidx.exifinterface:exifinterface:"))

        val privacy = repoFile("PRIVACY_POLICY.md").readText()
        assertTrue(privacy.contains("**Version:** `1.1.0`"))
    }
}
