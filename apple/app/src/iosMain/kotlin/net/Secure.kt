package java.security

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned

class SecureRandom { fun nextBytes(b: ByteArray) = b.usePinned { platform.posix.arc4random_buf(it.addressOf(0), b.size.convert()) } }
