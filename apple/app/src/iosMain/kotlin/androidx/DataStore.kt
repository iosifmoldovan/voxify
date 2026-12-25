package androidx.datastore.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import java.io.File
import kotlin.properties.ReadOnlyProperty
import okio.Path.Companion.toPath

fun preferencesDataStore(name: String): ReadOnlyProperty<Context, DataStore<Preferences>> {
    var one: DataStore<Preferences>? = null
    return ReadOnlyProperty { context, _ -> one ?: PreferenceDataStoreFactory.createWithPath(produceFile = { File(context.filesDir, "$name.preferences_pb").path.toPath() }).also { one = it } }
}
