package com.everettjf.scriptwidget.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavController
import com.everettjf.scriptwidget.AppServices
import com.everettjf.scriptwidget.SystemModules
import com.everettjf.scriptwidget.core.system.ContactRules
import com.everettjf.scriptwidget.core.system.DocumentImporter
import com.everettjf.scriptwidget.core.system.DocumentRules
import com.everettjf.scriptwidget.core.system.NotificationsModule
import com.everettjf.scriptwidget.core.system.PhotoEntry
import com.everettjf.scriptwidget.core.system.PhotoLimits
import com.everettjf.scriptwidget.core.system.SystemLog
import com.everettjf.scriptwidget.core.system.SystemReject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Where the user gives widgets access to system data. Widgets run in the
 * background and can never prompt, so every permission request, source
 * selection and account connection happens here.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SystemAccessScreen(navigation: NavController) {
    val context = LocalContext.current
    val stores = remember { SystemModules.stores(context) }
    val scope = rememberCoroutineScope()
    // Bumped after every change, and when returning from system settings, to re-read state.
    var revision by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf("") }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) { revision += 1 } }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    fun openAppSettings() = context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    val notificationRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        stores.prompts.markAsked(NotificationsModule.PROMPT)
        SystemLog.call("access.notifications.request", "granted=$granted")
        revision += 1
    }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(PhotoLimits.MAXIMUM_SELECTED)) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            val added = withContext(Dispatchers.IO) { stores.photoImporter.import(uris) }
            message = if (added == uris.size) "Added $added photo${if (added == 1) "" else "s"}." else "Added $added of ${uris.size}. At most ${PhotoLimits.MAXIMUM_SELECTED} photos can be selected; some images could not be read."
            revision += 1
        }
    }
    // The installation a document or contact picker was opened for; it survives the trip to the picker.
    var pickTarget by rememberSaveable { mutableStateOf("") }
    val documentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val target = pickTarget
        if (uris.isNotEmpty() && target.isNotEmpty()) scope.launch {
            val outcomes = withContext(Dispatchers.IO) { stores.documentImporter.import(target, uris) }
            message = documentMessage(outcomes)
            revision += 1
        }
    }
    val contactPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickContact()) { uri ->
        val target = pickTarget
        if (uri != null && target.isNotEmpty()) scope.launch {
            val stored = withContext(Dispatchers.IO) { stores.contactImporter.importPicked(target, uri) }
            message = if (stored) "Contact added." else "The contact could not be added. A widget can hold at most ${ContactRules.MAXIMUM_SELECTED} contacts."
            revision += 1
        }
    }
    val contactSessionPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val target = pickTarget
        val session = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && session != null && target.isNotEmpty()) scope.launch {
            val stored = withContext(Dispatchers.IO) { stores.contactImporter.importSession(target, session) }
            message = if (stored > 0) "Added $stored contact${if (stored == 1) "" else "s"}." else "No contact could be added."
            revision += 1
        }
    }

    Scaffold(topBar = {
        TopAppBar(title = { Text("System Access") }, navigationIcon = { IconButton(onClick = { navigation.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } })
    }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
            ListItem(headlineContent = { Text("Widgets cannot ask for access") },
                supportingContent = { Text("Widgets run in the background. Allow access, choose sources and connect accounts here; a widget only sees what you allow, and only if its package declares the capability.") })
            if (message.isNotEmpty()) ListItem(headlineContent = { Text(message, color = MaterialTheme.colorScheme.primary) })

            // MARK: Photos
            AccessSection("Photos")
            val photos = remember(revision) { runCatching { stores.photoLibrary.list() }.getOrNull() }
            ListItem(headlineContent = { Text(if (photos == null) "Selected photos could not be read" else "${photos.size} of ${PhotoLimits.MAXIMUM_SELECTED} photos selected") },
                supportingContent = { Text("Photos you choose are copied into ScriptWidget as small thumbnails (at most 768 px) without location or camera details. Widgets never see your library, and no storage permission is used.") })
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = photos != null && photos.size < PhotoLimits.MAXIMUM_SELECTED, onClick = {
                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }) { Text("Choose photos") }
                OutlinedButton(enabled = photos == null || photos.isNotEmpty(), onClick = { stores.photoLibrary.clear(); SystemLog.call("access.photos.clear", "ok"); revision += 1 }) { Text("Remove all") }
            }
            if (!photos.isNullOrEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (photo in photos) PhotoTile(photo, load = { stores.photoLibrary.read(photo) }, remove = { stores.photoLibrary.remove(photo.id); SystemLog.call("access.photos.remove", "ok"); revision += 1 })
            }

            // MARK: Notifications
            AccessSection("Notifications")
            val notificationStatus = remember(revision) { stores.notifications.authorization() }
            val pendingCount = remember(revision) { runCatching { stores.notificationStore.all().size }.getOrDefault(0) }
            ListItem(headlineContent = { Text(when (notificationStatus) { "authorized" -> "Notifications allowed"; "denied" -> "Notifications denied"; else -> "Notifications not requested" }) },
                supportingContent = { Text("$pendingCount reminder${if (pendingCount == 1) "" else "s"} scheduled by widgets. Reminders arrive within about ten minutes of their time; Android may delay them further to save battery.") })
            OutlinedButton(modifier = Modifier.padding(horizontal = 16.dp), onClick = {
                if (notificationStatus == "denied") openAppSettings() else notificationRequest.launch(Manifest.permission.POST_NOTIFICATIONS)
            }) { Text(if (notificationStatus == "authorized") "Review notification permission" else "Allow notifications") }

            // MARK: Alarms and timers
            AccessSection("Alarms and timers")
            val alarmCount = remember(revision) { runCatching { stores.alarmStore.all().size }.getOrDefault(0) }
            ListItem(headlineContent = { Text(when (notificationStatus) { "authorized" -> "Alarms can notify you"; "denied" -> "Alarms need notifications, which are denied"; else -> "Alarms need notifications, which are not requested yet" }) },
                supportingContent = { Text("$alarmCount alarm${if (alarmCount == 1) "" else "s"} or timer${if (alarmCount == 1) "" else "s"} kept for widgets. Android has no system alarm screen for apps like this one: an alarm arrives as a notification within about ten minutes of its time, without snooze. Allow each widget below.") })

            // MARK: GitHub
            AccessSection("GitHub")
            var token by remember { mutableStateOf("") }
            var connecting by remember { mutableStateOf(false) }
            val accountResult = remember(revision) { runCatching { stores.serviceConnections.summary() } }
            val account = accountResult.getOrNull()
            val vaultError = if (accountResult.isFailure) "unreadable" else ""
            if (account != null) {
                ListItem(headlineContent = { Text("Connected as ${account.username}") },
                    supportingContent = { Text("The token is encrypted with a key in the Android Keystore. Widgets can only read your public profile numbers after you allow them below; they never receive the token.") },
                    trailingContent = { TextButton(onClick = { runCatching { stores.serviceConnections.disconnect() }; revision += 1 }) { Text("Disconnect") } })
            } else {
                ListItem(headlineContent = { Text(if (vaultError.isEmpty()) "Not connected" else "Stored account could not be read") },
                    supportingContent = { Text("Paste a fine-grained personal access token (github.com → Settings → Developer settings → Fine-grained tokens). No repository permission is needed for the profile. Signing in through the browser (OAuth device flow) is not included in Android 1.0.") })
                OutlinedTextField(token, onValueChange = { token = it.trim().take(255) }, label = { Text("github_pat_…") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(enabled = token.isNotEmpty() && !connecting, onClick = {
                        connecting = true
                        val entered = token
                        scope.launch {
                            val result = withContext(Dispatchers.IO) { runCatching { stores.serviceConnections.connect(entered) } }
                            connecting = false
                            token = ""
                            message = result.fold({ "GitHub connected as $it. Allow widgets below." }, { serviceMessage((it as? SystemReject)?.message) })
                            revision += 1
                        }
                    }) { Text(if (connecting) "Checking…" else "Connect") }
                    if (vaultError.isNotEmpty()) OutlinedButton(onClick = { runCatching { stores.serviceConnections.disconnect() }; revision += 1 }) { Text("Remove stored account") }
                }
            }

            // MARK: Synced documents ($icloud over a sync folder)
            SyncedDocumentsSection(stores, revision, changed = { revision += 1 }, report = { message = it })

            // MARK: Per-widget access
            AccessSection("Widgets")
            val packages = remember(revision) { AppServices.library.list().filter { item -> item.permissions.any { it in setOf("notifications", "services", "alarms", "documents", "contacts") } } }
            if (packages.isEmpty()) ListItem(headlineContent = { Text("No installed widget asks for notifications, alarms, files, contacts or GitHub") })
            for (item in packages) {
                val granted = stores.grants.capabilities(item.installation)
                ListItem(headlineContent = { Text(item.displayName) }, supportingContent = { Text("Access you give here stays on this device and is not copied when the widget is exported or duplicated.") })
                if ("notifications" in item.permissions) GrantRow("Schedule reminders", "notifications" in granted) { stores.grants.set(item.installation, "notifications", it); SystemLog.call("access.grant.notifications", "granted=$it"); revision += 1 }
                if ("services" in item.permissions) GrantRow(if (account == null) "Read GitHub profile (connect GitHub first)" else "Read GitHub profile", account?.grants?.contains(item.installation) == true, enabled = account != null) {
                    runCatching { stores.serviceConnections.setGrant(item.installation, it) }; SystemLog.call("access.grant.services", "granted=$it"); revision += 1
                }
                if ("alarms" in item.permissions) GrantRow("Start alarms and timers", "alarms" in granted) { stores.grants.set(item.installation, "alarms", it); SystemLog.call("access.grant.alarms", "granted=$it"); revision += 1 }

                // Files: JSON and CSV copies this widget may read.
                if ("documents" in item.permissions) {
                    val documents = remember(revision, item.installation) { runCatching { stores.documentStore.list(item.installation) }.getOrNull() }
                    ListItem(modifier = Modifier.padding(start = 16.dp),
                        headlineContent = { Text(if (documents == null) "Imported files could not be read" else "${documents.size} of ${DocumentRules.MAXIMUM_FILES} files imported", style = MaterialTheme.typography.bodyMedium) },
                        supportingContent = { Text("JSON and CSV files up to 256 KiB. ScriptWidget keeps a private copy for this widget only; the original is never changed, and the widget never learns where it is stored.") })
                    for (document in documents.orEmpty()) ListItem(modifier = Modifier.padding(start = 16.dp),
                        headlineContent = { Text(document.name, style = MaterialTheme.typography.bodyMedium) },
                        supportingContent = { Text("${document.type.uppercase()} · ${document.bytes} bytes") },
                        trailingContent = { Row {
                            if (document.source != null) TextButton(onClick = { scope.launch {
                                val outcome = withContext(Dispatchers.IO) { stores.documentImporter.refresh(item.installation, document.id) }
                                message = if (outcome == DocumentImporter.Outcome.IMPORTED) "File updated from its source." else documentMessage(listOf(outcome))
                                revision += 1
                            } }) { Text("Update") }
                            TextButton(onClick = { stores.documentImporter.remove(item.installation, document.id); revision += 1 }) { Text("Remove") }
                        } })
                    Row(Modifier.padding(start = 32.dp, end = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = documents != null && documents.size < DocumentRules.MAXIMUM_FILES, onClick = {
                            pickTarget = item.installation
                            documentPicker.launch(arrayOf("application/json", "text/*", "application/vnd.ms-excel", "application/octet-stream"))
                        }) { Text("Choose files") }
                        if (documents == null) OutlinedButton(onClick = { stores.documentImporter.release(stores.documentStore.clear(item.installation)); SystemLog.call("access.documents.reset", "ok"); revision += 1 }) { Text("Reset") }
                    }
                }

                // Contacts: the people this widget may show.
                if ("contacts" in item.permissions) {
                    val contacts = remember(revision, item.installation) { runCatching { stores.contactStore.list(item.installation) }.getOrNull() }
                    ListItem(modifier = Modifier.padding(start = 16.dp),
                        headlineContent = { Text(if (contacts == null) "Selected contacts could not be read" else "${contacts.size} of ${ContactRules.MAXIMUM_SELECTED} contacts selected", style = MaterialTheme.typography.bodyMedium) },
                        supportingContent = { Text("ScriptWidget has no access to your contacts. It keeps only the name, organization and up to three phone numbers and e-mail addresses of the people you pick here, for this widget only. Pick a contact again to update it.") })
                    for (contact in contacts.orEmpty()) ListItem(modifier = Modifier.padding(start = 16.dp),
                        headlineContent = { Text(contact.name.ifEmpty { "Unnamed contact" }, style = MaterialTheme.typography.bodyMedium) },
                        supportingContent = { Text("${contact.phones.size} phone number${if (contact.phones.size == 1) "" else "s"} · ${contact.emails.size} e-mail address${if (contact.emails.size == 1) "" else "es"}") },
                        trailingContent = { TextButton(onClick = { stores.contactStore.remove(item.installation, contact.id); SystemLog.call("access.contacts.remove", "ok"); revision += 1 }) { Text("Remove") } })
                    Row(Modifier.padding(start = 32.dp, end = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = contacts != null && contacts.size < ContactRules.MAXIMUM_SELECTED, onClick = {
                            pickTarget = item.installation
                            val remaining = ContactRules.MAXIMUM_SELECTED - (contacts?.size ?: 0)
                            val launched = stores.contactImporter.sessionPickerAvailable() && runCatching { contactSessionPicker.launch(stores.contactImporter.sessionPickerIntent(remaining)) }.isSuccess
                            if (!launched) runCatching { contactPicker.launch(null) }.onFailure { message = "No contacts app is available on this device." }
                        }) { Text("Choose contacts") }
                        if (contacts == null) OutlinedButton(onClick = { stores.contactStore.clear(item.installation); SystemLog.call("access.contacts.reset", "ok"); revision += 1 }) { Text("Reset") }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AccessSection(title: String) {
    HorizontalDivider(Modifier.padding(top = 8.dp))
    Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp))
}

@Composable
private fun GrantRow(title: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    ListItem(headlineContent = { Text(title, style = MaterialTheme.typography.bodyMedium) }, trailingContent = { Switch(checked, onCheckedChange = onChange, enabled = enabled) }, modifier = Modifier.padding(start = 16.dp))
}

@Composable
private fun PhotoTile(photo: PhotoEntry, load: () -> ByteArray?, remove: () -> Unit) {
    val image by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, photo.id) {
        value = withContext(Dispatchers.IO) { load()?.let { bytes -> runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull() } }
    }
    Column {
        val bitmap = image
        if (bitmap != null) Image(bitmap, contentDescription = "Selected photo, ${photo.width} by ${photo.height} pixels", modifier = Modifier.size(88.dp), contentScale = ContentScale.Crop)
        else Text("Unavailable", modifier = Modifier.size(88.dp), style = MaterialTheme.typography.labelSmall)
        TextButton(onClick = remove) { Text("Remove") }
    }
}

/** One sentence about a document import. File names are not repeated. */
private fun documentMessage(outcomes: List<DocumentImporter.Outcome>): String {
    val imported = outcomes.count { it == DocumentImporter.Outcome.IMPORTED }
    val reasons = outcomes.filter { it != DocumentImporter.Outcome.IMPORTED }.distinct().joinToString(" ") { when (it) {
        DocumentImporter.Outcome.UNSUPPORTED_TYPE -> "Only .json and .csv files can be imported."
        DocumentImporter.Outcome.TOO_LARGE -> "A file can be at most 256 KiB."
        DocumentImporter.Outcome.INVALID_CONTENT -> "A file was not valid UTF-8 JSON (object or array) or CSV (at most 500 rows and 32 unique column names)."
        DocumentImporter.Outcome.FULL -> "A widget can hold at most ${DocumentRules.MAXIMUM_FILES} files."
        else -> "A file could not be read."
    } }
    return "Imported $imported of ${outcomes.size} file${if (outcomes.size == 1) "" else "s"}. $reasons".trim()
}

/** A sentence for a `service_*` rejection. The token is never part of any message. */
private fun serviceMessage(rejection: String?): String = when (SystemLog.code(rejection.orEmpty())) {
    "service_credential" -> "That is not a fine-grained personal access token (it starts with github_pat_)."
    "service_expired" -> "GitHub did not accept the token. It may be expired or revoked."
    "service_rate_limit" -> "GitHub is rate limiting requests. Try again later."
    "service_permission" -> "GitHub refused the token for the profile request."
    "service_storage" -> "The token could not be stored securely on this device."
    else -> "GitHub could not be reached. Check the connection and try again."
}
