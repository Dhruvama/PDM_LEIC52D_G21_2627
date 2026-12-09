package isel.pdm.droidmentor.images

import androidx.compose.ui.graphics.ImageBitmap
import java.net.URI

/**
 * Loads an image from a [URI] and decodes it, to be displayed.
 *
 * Unlike [isel.pdm.droidmentor.domain.chat.images.ImageSource] and
 * [isel.pdm.droidmentor.domain.chat.images.ImageStore], which deal with the images' encoded content
 * (e.g. JPEG bytes), it produces decoded images. Since it depends on Compose's [ImageBitmap],
 * it lives in the app module rather than in `core`.
 */
typealias ImageLoader = suspend (URI) -> Result<ImageBitmap>
