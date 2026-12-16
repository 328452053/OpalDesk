package io.github.lengsukq.opaldesk.resourcepacks

import android.content.Context
import java.io.File
import java.security.KeyFactory
import java.security.interfaces.ECPublicKey
import java.security.spec.X509EncodedKeySpec
import kotlin.io.encoding.Base64

private const val SAMPLE_DIRECTORY = "resourcepacks/samples"
private const val SAMPLE_PIN_FILE = "$SAMPLE_DIRECTORY/pin.json"
private const val SAMPLE_CATALOG_FILE = "$SAMPLE_DIRECTORY/catalog.json"

/** The sample key can authorize only exact hashes shipped in the app's own assets. */
object AndroidResourcePacks {
    private data class Bundled(val verifier: ResourcePackVerifier, val entries: List<ResourceCatalogEntry>)

    private var bundled: Bundled? = null
    private val stores = mutableMapOf<File, ResourcePackStore>()

    @Synchronized fun get(context: Context, target: String): ResourcePackStore {
        require(target == "android-host" || target == "android-cast")
        val directory = File(context.filesDir, "opal-resource-packs/$target")
        return stores.getOrPut(directory) { ResourcePackStore(directory, bundled(context).verifier, target) }
    }

    @Synchronized fun samples(context: Context, target: String): List<ResourceCatalogEntry> =
        bundled(context).entries.filter { target in it.metadata.targets }

    @Synchronized fun installSample(context: Context, target: String, id: String): ResourcePack {
        val entry = samples(context, target).firstOrNull { it.metadata.id == id }
            ?: error("Bundled resource not available")
        val bytes = asset(context, "$SAMPLE_DIRECTORY/${entry.path}", entry.size)
        require(bytes.size == entry.size && sha256(bytes) == entry.sha256)
        return get(context, target).install(bytes, entry.metadata.channel)
    }

    private fun bundled(context: Context): Bundled {
        bundled?.let { return it }
        val pins = ResourceJson.parse(asset(context, SAMPLE_PIN_FILE, 4096))
        pins.fields(setOf("keyId", "publicKey", "sha256"))
        val key = pins.text("keyId", 64)
        val publicKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(
            Base64.decode(pins.text("publicKey", 256)))) as ECPublicKey
        val hashes = pins.getJSONArray("sha256")
        require(hashes.length() in 1..64)
        val allowed = (0 until hashes.length()).map {
            hashes.getString(it).also { digest -> require(digest.matches(Regex("[0-9a-f]{64}"))) }
        }.toSet()
        val verifier = ResourcePackVerifier(mapOf(key to publicKey), mapOf(key to allowed))
        val catalog = verifier.verifyCatalog(asset(context, SAMPLE_CATALOG_FILE, MAX_ENVELOPE_BYTES))
        return Bundled(verifier, catalog.entries.filter {
            ResourcePackVersion(it.metadata.id, it.metadata.versionCode) !in catalog.revoked
        }).also { bundled = it }
    }

    private fun asset(context: Context, path: String, limit: Int): ByteArray =
        context.assets.open(path).use { readResourceBytes(it, limit) }
}
