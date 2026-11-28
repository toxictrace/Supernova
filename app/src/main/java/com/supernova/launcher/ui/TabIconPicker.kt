package com.supernova.launcher.ui

import android.content.Context
import android.widget.Toast
import com.supernova.launcher.R
import com.supernova.launcher.data.DrawerGroup
import com.supernova.launcher.data.GalleryIconCodec
import com.supernova.launcher.data.Pref
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// A drawer tab's icon, from its page in Drawer groups: Default (its glyph or
// letter), an app's icon, a pack icon or a photo. Stored as picked, at once;
// a tab draws its picture as it is, never reshaped.
object TabIconPicker {

    fun showAll(
        context: Context,
        scope: CoroutineScope,
        viewModel: LauncherViewModel,
        pickPhoto: PhotoPicker
    ) {
        fun save(pack: String?, name: String?, photo: String?) {
            viewModel.set(Pref.drawerAllTabIconPack, pack.orEmpty())
            viewModel.set(Pref.drawerAllTabIconName, name.orEmpty())
            viewModel.set(Pref.drawerAllTabIconBase64, photo.orEmpty())
        }
        val onPhoto = { fromFiles: Boolean ->
            pickPhoto(fromFiles) { uri ->
                if (uri != null) scope.launch {
                    val encoded = withContext(Dispatchers.IO) { GalleryIconCodec.encode(context.applicationContext, uri) }
                    if (encoded == null) Toast.makeText(context, R.string.photo_load_failed, Toast.LENGTH_SHORT).show()
                    else save(null, null, encoded)
                }
            }
        }
        IconPickerSheet.show(context, scope, viewModel, onPickPhoto = onPhoto) { pack, name -> save(pack, name, null) }
    }

    fun show(
        context: Context,
        scope: CoroutineScope,
        viewModel: LauncherViewModel,
        group: DrawerGroup,
        pickPhoto: PhotoPicker
    ) {
        fun save(pack: String?, name: String?, photo: String?) {
            viewModel.setGroupIcon(
                group.id,
                group.copy(iconPack = pack, iconName = name, iconBase64 = photo, iconRaw = false)
            )
        }
        val onPhoto = { fromFiles: Boolean ->
            pickPhoto(fromFiles) { uri ->
                if (uri != null) {
                    scope.launch {
                        val encoded = withContext(Dispatchers.IO) {
                            GalleryIconCodec.encode(context.applicationContext, uri)
                        }
                        if (encoded == null) {
                            Toast.makeText(context, R.string.photo_load_failed, Toast.LENGTH_SHORT).show()
                        } else {
                            save(null, null, encoded)
                        }
                    }
                }
            }
        }
        IconPickerSheet.show(context, scope, viewModel, onPickPhoto = onPhoto) { pack, name ->
            save(pack, name, null)
        }
    }
}
