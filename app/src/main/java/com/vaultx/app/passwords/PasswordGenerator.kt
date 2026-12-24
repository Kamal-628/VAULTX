package com.vaultx.app.passwords

import java.security.SecureRandom
import kotlin.math.log2

data class GeneratedPassword(
    val value: String,
    val entropyBits: Double
)

/**
 * Original CSPRNG-backed password, passphrase, and PIN generator.
 * Uses java.security.SecureRandom — never uses Math.random() or kotlin.random.Random.
 */
object PasswordGenerator {
    private val rng = SecureRandom()

    private const val LOWER = "abcdefghijklmnopqrstuvwxyz"
    private const val UPPER = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private const val DIGITS = "0123456789"
    private const val SYMBOLS = "!@#\$%^&*()-_=+[]{}:;,.?"
    private const val AMBIGUOUS = "0O1lI|"

    // Original compact vocabulary of common, easy-to-spell everyday words (no third-party wordlist copied).
    private val words = arrayOf(
        "anchor", "apple", "apron", "atlas", "autumn", "badge", "bamboo", "basin", "beacon", "berry",
        "birch", "bison", "blanket", "bloom", "board", "boulder", "branch", "breeze", "bridge", "bright",
        "brook", "bucket", "cabin", "cactus", "camera", "candle", "canyon", "carbon", "carpet", "castle",
        "cedar", "chalk", "cherry", "chime", "cider", "circle", "cliff", "clock", "cloud", "clover",
        "cobalt", "coffee", "comet", "compass", "copper", "coral", "corner", "cotton", "cradle", "creek",
        "crisp", "crown", "crystal", "current", "cypress", "daisy", "dawn", "delta", "desert", "diamond",
        "dolphin", "dragon", "drift", "drum", "eagle", "ember", "emerald", "engine", "evening", "falcon",
        "feather", "fennel", "fern", "field", "fig", "finn", "fjord", "flame", "flint", "flora",
        "forest", "fossil", "fountain", "frost", "garden", "garnet", "geyser", "glacier", "globe", "grain",
        "granite", "grape", "gravel", "grove", "guitar", "harbor", "harvest", "haven", "hazel", "heath",
        "helmet", "heron", "hickory", "hill", "honey", "horizon", "indigo", "island", "ivory", "jacket",
        "jasper", "juniper", "kayak", "kettle", "kingdom", "kite", "koala", "lagoon", "lantern", "larch",
        "laurel", "lavender", "ledge", "lemon", "lichen", "lighthouse", "lilac", "linen", "lotus", "lumber",
        "lunar", "magnet", "mango", "maple", "marble", "market", "meadow", "melon", "mercury", "mesa",
        "mirror", "mist", "monarch", "monsoon", "morning", "moss", "mountain", "mulberry", "nectar", "needle",
        "noble", "north", "nutmeg", "oasis", "ocean", "olive", "onion", "opal", "orange", "orbit",
        "orchid", "origin", "osprey", "otter", "paddle", "palace", "palm", "panda", "paper", "parcel",
        "path", "pebble", "pelican", "pencil", "pepper", "petal", "pewter", "piano", "pillow", "pine",
        "planet", "plaza", "plover", "plum", "pocket", "poplar", "porch", "portal", "prairie", "prism",
        "quartz", "quiver", "rabbit", "radar", "radius", "rain", "rapids", "raven", "record", "reed",
        "reef", "ribbon", "ridge", "ripple", "river", "robin", "rocket", "rowan", "ruby", "saddle",
        "saffron", "sail", "salmon", "sand", "sapphire", "saturn", "savanna", "scarlet", "scooter", "scroll",
        "season", "sequoia", "shadow", "shell", "shield", "shore", "silver", "slate", "slope", "smoke",
        "snow", "solar", "sorrel", "south", "spark", "sparrow", "spice", "spiral", "spring", "spruce",
        "stable", "star", "steam", "stone", "storm", "stream", "summit", "sunset", "swift", "symbol",
        "table", "tango", "teapot", "temple", "thistle", "thrush", "thunder", "thyme", "ticket", "tiger",
        "timber", "topaz", "torch", "tower", "trail", "transit", "trolley", "tundra", "tunnel", "turkey",
        "turtle", "twilight", "umber", "union", "valley", "velvet", "veranda", "violet", "voyage", "walnut",
        "wander", "water", "weaver", "willow", "window", "winter", "wisdom", "wonder", "yarrow", "zenith"
    )

    fun generateRandom(
        length: Int = 20,
        includeLower: Boolean = true,
        includeUpper: Boolean = true,
        includeDigits: Boolean = true,
        includeSymbols: Boolean = true,
        avoidAmbiguous: Boolean = false
    ): GeneratedPassword {
        val safeLen = length.coerceIn(6, 64)
        val pools = buildList {
            if (includeLower) add(LOWER)
            if (includeUpper) add(UPPER)
            if (includeDigits) add(DIGITS)
            if (includeSymbols) add(SYMBOLS)
        }.map { pool ->
            if (avoidAmbiguous) pool.filterNot { it in AMBIGUOUS } else pool
        }.filter { it.isNotEmpty() }

        val activePools = if (pools.isEmpty()) listOf(LOWER + DIGITS) else pools
        val combined = activePools.joinToString("")

        val chars = CharArray(safeLen)
        // Ensure at least one character from each selected class when length permits
        var i = 0
        for (pool in activePools) {
            if (i < safeLen) {
                chars[i++] = pool[rng.nextInt(pool.length)]
            }
        }
        while (i < safeLen) {
            chars[i++] = combined[rng.nextInt(combined.length)]
        }
        // Fisher-Yates shuffle
        for (j in chars.lastIndex downTo 1) {
            val k = rng.nextInt(j + 1)
            val tmp = chars[j]
            chars[j] = chars[k]
            chars[k] = tmp
        }
        val entropy = safeLen * log2(combined.toSet().size.coerceAtLeast(2).toDouble())
        return GeneratedPassword(String(chars), entropy)
    }

    fun generatePassphrase(
        wordCount: Int = 5,
        separator: String = "-",
        capitalize: Boolean = true,
        includeNumber: Boolean = true
    ): GeneratedPassword {
        val count = wordCount.coerceIn(3, 8)
        val chosen = MutableList(count) {
            val w = words[rng.nextInt(words.size)]
            if (capitalize) w.replaceFirstChar { it.uppercaseChar() } else w
        }
        if (includeNumber) {
            val idx = rng.nextInt(count)
            chosen[idx] = chosen[idx] + (10 + rng.nextInt(90))
        }
        val entropy = count * log2(words.size.toDouble()) + if (includeNumber) log2(90.0) else 0.0
        return GeneratedPassword(chosen.joinToString(separator), entropy)
    }

    fun generatePin(length: Int = 6): GeneratedPassword {
        val safeLen = length.coerceIn(4, 12)
        val value = buildString(safeLen) {
            repeat(safeLen) { append(DIGITS[rng.nextInt(DIGITS.length)]) }
        }
        return GeneratedPassword(value, safeLen * log2(10.0))
    }
}
