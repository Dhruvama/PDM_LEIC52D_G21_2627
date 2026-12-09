package isel.pdm.droidmentor.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import isel.pdm.droidmentor.R
import isel.pdm.droidmentor.images.ImageLoader
import isel.pdm.droidmentor.ui.theme.DefaultDarkColors
import isel.pdm.droidmentor.ui.theme.DefaultLightColors
import isel.pdm.droidmentor.ui.theme.DroidMentorTheme
import isel.pdm.droidmentor.ui.theme.LocalAppColors
import java.net.URI

const val ASYNC_IMAGE_LOADING_TAG = "async_image_loading"
const val ASYNC_IMAGE_SUCCESS_TAG = "async_image_success"
const val ASYNC_IMAGE_ERROR_TAG = "async_image_error"


/**
 * The CompositionLocal used to provide an [ImageLoader] to the UI tree. If none is provided (e.g.
 * in previews), every image is displayed as not available.
 */
val LocalImageLoader = staticCompositionLocalOf<ImageLoader> {
    { Result.failure(UnsupportedOperationException("No ImageLoader provided")) }
}

/** Represents the state of an asynchronous image load. */
private sealed class AsyncImageState {
    data object Loading : AsyncImageState()
    data class Success(val bitmap: ImageBitmap) : AsyncImageState()
    data object Error : AsyncImageState()
}

/**
 * Displays the image with the given [uri], loaded in the background: a progress indicator
 * meanwhile, and an icon if it is not available.
 *
 * @param uri The URI of the image.
 * @param contentDescription Describes the image for accessibility.
 * @param modifier Modifier applied to the image. Must define its size.
 * @param contentScale How the image fills its bounds.
 * @param loader Loads the image.
 */
@Composable
fun AsyncImage(
    uri: URI,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    loader: ImageLoader = LocalImageLoader.current,
) {
    val state by produceState<AsyncImageState>(AsyncImageState.Loading, uri, loader) {
        value = AsyncImageState.Loading
        value = loader(uri).fold(
            onSuccess = { AsyncImageState.Success(it) },
            onFailure = { AsyncImageState.Error },
        )
    }
    AsyncImageContent(state, contentDescription, modifier, contentScale)
}

/** Displays the given [state] of the image. */
@Composable
private fun AsyncImageContent(
    state: AsyncImageState,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val colors = LocalAppColors.current

    Box(
        modifier = modifier.background(colors.surface),
        contentAlignment = Alignment.Center,
    ) {
        when (state) {
            is AsyncImageState.Loading -> CircularProgressIndicator(
                modifier = Modifier.size(24.dp).testTag(ASYNC_IMAGE_LOADING_TAG),
                color = colors.accent,
                strokeWidth = 2.dp,
            )

            is AsyncImageState.Success -> Image(
                bitmap = state.bitmap,
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize().testTag(ASYNC_IMAGE_SUCCESS_TAG),
                contentScale = contentScale,
            )

            is AsyncImageState.Error -> Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = stringResource(R.string.image_not_available),
                modifier = Modifier.testTag(ASYNC_IMAGE_ERROR_TAG),
                tint = colors.textSecondary,
            )
        }
    }
}

//==================================== TESTS/PREVIEWS ====================================//

/** A sample image: a sun over a green field. */
private fun previewBitmap(): ImageBitmap {
    val bitmap = ImageBitmap(width = 200, height = 200)
    val canvas = Canvas(bitmap)
    canvas.drawRect(0f, 0f, 200f, 200f, Paint().apply { color = Color(0xFF81D4FA) })
    canvas.drawCircle(Offset(140f, 60f), 25f, Paint().apply { color = Color(0xFFFFEB3B) })
    canvas.drawRect(0f, 130f, 200f, 200f, Paint().apply { color = Color(0xFF66BB6A) })
    return bitmap
}

@Preview
@Composable
private fun AsyncImageSuccessPreview() {
    DroidMentorTheme(colors = DefaultDarkColors) {
        AsyncImageContent(
            state = AsyncImageState.Success(remember { previewBitmap() }),
            contentDescription = null,
            modifier = Modifier.size(72.dp),
        )
    }
}

@Preview
@Composable
private fun AsyncImageLoadingPreview() {
    DroidMentorTheme(colors = DefaultDarkColors) {
        AsyncImageContent(AsyncImageState.Loading, contentDescription = null, Modifier.size(72.dp))
    }
}

@Preview
@Composable
private fun AsyncImageErrorDarkPreview() {
    DroidMentorTheme(colors = DefaultDarkColors) {
        AsyncImageContent(AsyncImageState.Error, contentDescription = null, Modifier.size(72.dp))
    }
}

@Preview
@Composable
private fun AsyncImageErrorLightPreview() {
    DroidMentorTheme(colors = DefaultLightColors) {
        AsyncImageContent(AsyncImageState.Error, contentDescription = null, Modifier.size(72.dp))
    }
}
