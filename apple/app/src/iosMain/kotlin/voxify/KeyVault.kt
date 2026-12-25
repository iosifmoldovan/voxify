package ro.voxify.app.data

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import okhttp3.toBytes
import okhttp3.toData
import platform.CoreCrypto.CCCrypt
import platform.CoreCrypto.CCHmac
import platform.CoreCrypto.kCCAlgorithmAES
import platform.CoreCrypto.kCCDecrypt
import platform.CoreCrypto.kCCEncrypt
import platform.CoreCrypto.kCCHmacAlgSHA256
import platform.CoreCrypto.kCCOptionPKCS7Padding
import platform.CoreCrypto.kCCSuccess
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecReturnData
import platform.Security.kSecValueData
import platform.posix.size_tVar

/** Keeps keys readable only by this app on this device: what is stored is encrypted with a secret that lies in the Keychain. */
object KeyVault : Vault {
    private const val SERVICE = "ro.voxify.app"
    private val secret: ByteArray by lazy { read() ?: ByteArray(32).also { SecureRandom().nextBytes(it); write(it) } }
    private val lockKey by lazy { MessageDigest.getInstance("SHA-256").digest(secret + 1) }
    private val sealKey by lazy { MessageDigest.getInstance("SHA-256").digest(secret + 2) }

    private fun query(vararg more: Pair<platform.CoreFoundation.CFTypeRef?, platform.CoreFoundation.CFTypeRef?>) =
        CFDictionaryCreateMutable(null, 0, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr).also { d ->
            CFDictionaryAddValue(d, kSecClass, kSecClassGenericPassword)
            CFDictionaryAddValue(d, kSecAttrService, CFBridgingRetain(SERVICE))
            CFDictionaryAddValue(d, kSecAttrAccount, CFBridgingRetain("vault"))
            more.forEach { (k, v) -> CFDictionaryAddValue(d, k, v) }
        }
    private fun read(): ByteArray? = memScoped {
        val out = alloc<CFTypeRefVar>()
        if (SecItemCopyMatching(query(kSecReturnData to kCFBooleanTrue), out.ptr) == errSecSuccess) (CFBridgingRelease(out.value) as? NSData)?.toBytes() else null
    }
    private fun write(b: ByteArray) { SecItemAdd(query(kSecValueData to CFBridgingRetain(b.toData()), kSecAttrAccessible to kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly), null) }

    private fun crypt(op: UInt, iv: ByteArray, data: ByteArray): ByteArray? = memScoped {
        val out = ByteArray(data.size + 16)
        val n = alloc<size_tVar>()
        val status = lockKey.usePinned { k -> iv.usePinned { i -> out.usePinned { o ->
            // An empty text has no first letter to point at.
            (if (data.isEmpty()) ByteArray(1) else data).usePinned { d -> CCCrypt(op, kCCAlgorithmAES, kCCOptionPKCS7Padding, k.addressOf(0), 32.convert(), i.addressOf(0), d.addressOf(0), data.size.convert(), o.addressOf(0), out.size.convert(), n.ptr) }
        } } }
        if (status == kCCSuccess) out.copyOf(n.value.toInt()) else null
    }
    private fun mark(data: ByteArray): ByteArray = ByteArray(32).also { out -> out.usePinned { o -> sealKey.usePinned { k -> data.usePinned { d -> CCHmac(kCCHmacAlgSHA256, k.addressOf(0), 32.convert(), d.addressOf(0), data.size.convert(), o.addressOf(0)) } } } }

    override fun seal(text: String): String {
        val iv = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val body = iv + crypt(kCCEncrypt, iv, text.encodeToByteArray())!!
        return Base64.encodeToString(body + mark(body), Base64.NO_WRAP)
    }
    override fun open(sealed: String): String? = try {
        val all = Base64.decode(sealed, Base64.NO_WRAP)
        val body = all.copyOf(all.size - 32)
        if (!mark(body).contentEquals(all.copyOfRange(all.size - 32, all.size))) null else crypt(kCCDecrypt, body.copyOf(16), body.copyOfRange(16, body.size))?.decodeToString()
    } catch (_: Exception) { null }
}
