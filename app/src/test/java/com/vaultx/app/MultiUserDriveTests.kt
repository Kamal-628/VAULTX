package com.vaultx.app

import com.vaultx.app.backup.DriveBackupManager
import com.vaultx.app.backup.DriveHttpResponse
import com.vaultx.app.backup.DriveHttpTransport
import com.vaultx.app.backup.GoogleDriveClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiUserDriveTests {

    @Test
    fun accountNamespacesAreStrictlyIsolatedAndCaseInsensitive() {
        val alice = DriveBackupManager.accountNamespace("Alice@Example.com")
        val aliceLower = DriveBackupManager.accountNamespace("  alice@example.com  ")
        val bob = DriveBackupManager.accountNamespace("bob@example.com")

        assertEquals(alice, aliceLower)
        assertNotEquals(alice, bob)
        assertNotEquals(
            DriveBackupManager.acctKey("alice@example.com", "folder_id"),
            DriveBackupManager.acctKey("bob@example.com", "folder_id")
        )
        assertNotEquals(
            DriveBackupManager.acctKey("alice@example.com", "history"),
            DriveBackupManager.acctKey("bob@example.com", "history")
        )
        assertTrue(DriveBackupManager.normalizeEmail("  User@Domain.COM ") == "user@domain.com")
        assertNull(DriveBackupManager.normalizeEmail("not-an-email"))
        assertNull(DriveBackupManager.normalizeEmail("   "))
    }

    @Test
    fun driveClientIsolatesTokensAndListsPerUserBackups() {
        val seenTokens = mutableListOf<String>()
        val transport = object : DriveHttpTransport {
            override fun request(
                method: String,
                url: String,
                headers: Map<String, String>,
                body: ByteArray?
            ): DriveHttpResponse {
                val auth = headers["Authorization"].orEmpty()
                seenTokens += auth
                return when {
                    auth == "Bearer token-alice" && url.contains("list") -> DriveHttpResponse(200, """{"files":[]}""".toByteArray())
                    auth == "Bearer token-alice" -> DriveHttpResponse(
                        200,
                        """{"files":[{"id":"alice_1","name":"vaultx-alice.vaultx","modifiedTime":"2026-12-23T12:00:00Z","size":"4096"}]}""".toByteArray()
                    )
                    auth == "Bearer token-bob" -> DriveHttpResponse(
                        200,
                        """{"files":[{"id":"bob_1","name":"vaultx-bob.vaultx","modifiedTime":"2026-12-23T13:00:00Z","size":"8192"}]}""".toByteArray()
                    )
                    else -> DriveHttpResponse(401, "{}".toByteArray())
                }
            }
        }
        val client = GoogleDriveClient(transport = transport, maxRetries = 1)
        val aliceFiles = client.listBackups("token-alice", "folder-alice")
        val bobFiles = client.listBackups("token-bob", "folder-bob")

        assertEquals(listOf("vaultx-alice.vaultx"), aliceFiles.map { it.name })
        assertEquals(listOf("vaultx-bob.vaultx"), bobFiles.map { it.name })
        assertTrue(seenTokens.contains("Bearer token-alice"))
        assertTrue(seenTokens.contains("Bearer token-bob"))
    }
}
