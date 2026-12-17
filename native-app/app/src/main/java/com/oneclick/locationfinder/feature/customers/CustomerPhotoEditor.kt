package com.oneclick.locationfinder.feature.customers

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import com.oneclick.locationfinder.core.photo.CustomerPhotoStore
import com.oneclick.locationfinder.ui.strings.AppStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun CustomerPhotoEditor(
    strings: AppStrings,
    photoPath: String,
    onPhotoPicked: suspend (Uri) -> Unit,
    onRemovePhoto: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val photoStore = remember { CustomerPhotoStore(context) }
    val scope = rememberCoroutineScope()
    var captureTargetPath by rememberSaveable { mutableStateOf<String?>(null) }
    var showPreview by remember { mutableStateOf(false) }
    val takePictureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture(),
    ) { success ->
        val target = captureTargetPath?.let(::File)
        captureTargetPath = null
        if (success && target != null) {
            scope.launch {
                onPhotoPicked(target.toUri())
                withContext(Dispatchers.IO) { target.delete() }
            }
        } else if (target != null) {
            scope.launch(Dispatchers.IO) { target.delete() }
        }
    }
    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            scope.launch { onPhotoPicked(uri) }
        }
    }
    val thumbnailResult by produceState<Pair<Boolean, android.graphics.Bitmap?>?>(null, photoPath) {
        value = if (photoPath.isBlank()) {
            Pair(true, null)
        } else {
            val bitmap = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(photoPath) }
            Pair(true, bitmap)
        }
    }
    val thumbnail = thumbnailResult?.second

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = strings.photoAddTitle,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            if (photoPath.isNotBlank()) {
                TextButton(onClick = onRemovePhoto) {
                    Text(strings.photoRemove)
                }
            }
        }
        if (thumbnail != null) {
            Image(
                bitmap = thumbnail.asImageBitmap(),
                contentDescription = strings.photoDescription,
                modifier = Modifier
                    .padding(top = 8.dp)
                    .size(112.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { showPreview = true },
            )
        } else if (thumbnailResult?.first == true && photoPath.isNotBlank()) {
            Text(
                text = strings.photoMissing,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = {
                    scope.launch {
                        val target = photoStore.createCaptureTarget()
                        captureTargetPath = target.absolutePath
                        val launched = runCatching {
                            takePictureLauncher.launch(photoStore.captureUri(target))
                        }.isSuccess
                        if (!launched) {
                            captureTargetPath = null
                            withContext(Dispatchers.IO) { target.delete() }
                        }
                    }
                },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) {
                Text(
                    text = strings.photoTake,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            OutlinedButton(
                onClick = {
                    runCatching {
                        galleryLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    }
                },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) {
                Text(
                    text = strings.photoGallery,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    if (showPreview && thumbnail != null) {
        Dialog(
            onDismissRequest = { showPreview = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(
                modifier = Modifier.fillMaxSize().background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    bitmap = thumbnail.asImageBitmap(),
                    contentDescription = strings.photoDescription,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().clickable { showPreview = false },
                )
            }
        }
    }
}
