package home.tv.tv7

import android.content.res.Resources
import androidx.annotation.ArrayRes
import androidx.annotation.StringRes
import java.util.Locale

/** The app's text in one language: string resources on the TV, the same XML files in tests. */
interface Strings {
    /** The language the text is in, which a system language without a translation leaves at English. */
    val locale: Locale

    fun get(@StringRes id: Int, vararg args: Any): String

    fun array(@ArrayRes id: Int): List<String>
}

class ResourceStrings(private val resources: Resources) : Strings {
    override val locale: Locale = Locale.forLanguageTag(resources.getString(R.string.language_tag))

    override fun get(id: Int, vararg args: Any): String = resources.getString(id, *args)

    override fun array(id: Int): List<String> = resources.getStringArray(id).toList()
}
