@file:Suppress("unused", "UNUSED_PARAMETER")

package androidx.fragment.app

import android.app.Dialog
import android.content.Context

open class FragmentManager {
    open fun findFragmentByTag(tag: String?): Fragment? = null
}

open class Fragment {
    open fun getContext(): Context? = Context()
    open fun requireContext(): Context = Context()
}

open class DialogFragment : Fragment() {
    open fun show(manager: FragmentManager?, tag: String?) {}
    open fun dismiss() {}
    open fun dismissAllowingStateLoss() {}
    open fun getDialog(): Dialog? = null
}
