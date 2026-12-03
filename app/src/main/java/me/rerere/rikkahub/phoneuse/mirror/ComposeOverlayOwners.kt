package me.rerere.rikkahub.phoneuse.mirror

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner

/**
 * 悬浮窗里的 Compose 需要三个 Owner，但那个 View 不在任何 Activity 里，
 * 框架不会自动注入。这里造一组常驻的假 Owner 顶上。
 *
 * 生命周期固定 RESUMED：悬浮窗是常驻的，收起时整块 View 会被移除，
 * 不需要跟着 Activity 走生命周期。
 */
object ComposeOverlayOwners {

    private class OwnerImpl : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
        private val lifecycleRegistry = LifecycleRegistry(this)
        private val savedStateController = SavedStateRegistryController.create(this)
        private val store = ViewModelStore()

        init {
            savedStateController.performRestore(null)
            lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        }

        override val lifecycle: Lifecycle get() = lifecycleRegistry
        override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry
        override val viewModelStore: ViewModelStore get() = store
    }

    private val owner by lazy { OwnerImpl() }

    val lifecycleOwner: LifecycleOwner get() = owner
    val savedStateOwner: SavedStateRegistryOwner get() = owner
    val viewModelStoreOwner: ViewModelStoreOwner get() = owner
}