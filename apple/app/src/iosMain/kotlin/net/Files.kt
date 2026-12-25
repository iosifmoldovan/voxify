package kotlin.io

import java.io.File
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.NSFileSystemFreeSize
import platform.Foundation.NSNumber
import platform.Foundation.dateWithTimeIntervalSince1970

val File.usableSpace: Long get() = (NSFileManager.defaultManager.attributesOfFileSystemForPath(path, null)?.get(NSFileSystemFreeSize) as? NSNumber)?.longLongValue ?: Long.MAX_VALUE
fun File.setLastModified(ms: Long): Boolean = NSFileManager.defaultManager.setAttributes(mapOf<Any?, Any>(NSFileModificationDate to NSDate.dateWithTimeIntervalSince1970(ms / 1000.0)), path, null)
