@file:Suppress("unused", "UNUSED_PARAMETER")

package android.content.res

open class Resources {
    open fun getString(id: Int): String = ""
    open fun getIdentifier(name: String?, defType: String?, defPackage: String?): Int = 0
}
