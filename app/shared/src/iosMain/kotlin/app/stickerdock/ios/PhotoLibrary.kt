package app.stickerdock.ios

import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import platform.Photos.PHAccessLevelAddOnly
import platform.Photos.PHAssetCreationRequest
import platform.Photos.PHAssetResourceTypePhoto
import platform.Photos.PHAuthorizationStatusAuthorized
import platform.Photos.PHAuthorizationStatusLimited
import platform.Photos.PHPhotoLibrary

/** Saves pictures into Photos with add-only access (`NSPhotoLibraryAddUsageDescription` in Info.plist). */
internal object PhotoLibrary {
    /** Asks the first time; true when StickerDock may add pictures. */
    suspend fun askToAdd(): Boolean = suspendCoroutine { done ->
        PHPhotoLibrary.requestAuthorizationForAccessLevel(PHAccessLevelAddOnly) { status ->
            done.resume(status == PHAuthorizationStatusAuthorized || status == PHAuthorizationStatusLimited)
        }
    }

    /** Adds one picture (PNG, GIF or WebP data); false when Photos refused it. */
    suspend fun add(picture: ByteArray): Boolean = suspendCoroutine { done ->
        PHPhotoLibrary.sharedPhotoLibrary().performChanges({
            PHAssetCreationRequest.creationRequestForAsset()
                .addResourceWithType(PHAssetResourceTypePhoto, data = picture.toNSData(), options = null)
        }, completionHandler = { saved, _ -> done.resume(saved) })
    }
}
