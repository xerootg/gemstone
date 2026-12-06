package io.github.xerootg.zunelauncher.backup

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * One stored value as a settings file holds it, by its type there. A new kind here is one an older
 * version cannot read, so adding one raises [BackupFile.VERSION].
 */
@Serializable
sealed interface Stored {
    @Serializable @SerialName("text")
    data class Text(val value: String) : Stored

    @Serializable @SerialName("flag")
    data class Flag(val value: Boolean) : Stored

    @Serializable @SerialName("int")
    data class Whole(val value: Int) : Stored

    @Serializable @SerialName("long")
    data class Big(val value: Long) : Stored

    @Serializable @SerialName("float")
    data class Decimal(val value: Float) : Stored

    @Serializable @SerialName("texts")
    data class Texts(val value: List<String>) : Stored

    /**
     * A value the phone keeps sealed with its key store, carried opened. It only ever exists in
     * memory and inside the encrypted payload; before it is written to the phone it is sealed
     * again, with the importing install's own key.
     */
    @Serializable @SerialName("secret")
    data class Secret(val value: String) : Stored {
        override fun toString() = "Secret"
    }

    /** A JSON object kept in plain whose [field] alone is sealed, carried with that field opened. */
    @Serializable @SerialName("secret-in")
    data class SecretIn(val json: String, val field: String) : Stored {
        override fun toString() = "SecretIn($field)"
    }
}

/**
 * Everything an export carries: each settings file's values by key ([settings], by file name),
 * and the few whole files kept beside them ([files], by the name they go under here).
 */
@Serializable
data class Snapshot(
    val settings: Map<String, Map<String, Stored>> = emptyMap(),
    val files: Map<String, String> = emptyMap(),
)
