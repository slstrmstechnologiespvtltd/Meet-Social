package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.model.VerificationBadgeType
import com.example.ui.components.VerificationBadgeIcon
import com.example.ui.theme.MeetBlue
import com.example.viewmodel.MeetViewModel
import com.example.viewmodel.PlatformViewModel
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VerificationKycScreen(
    viewModel: MeetViewModel,
    platformViewModel: PlatformViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val profile by viewModel.myProfile.collectAsStateWithLifecycle()
    val application by platformViewModel.myKycApplication.collectAsStateWithLifecycle()
    val kycUploading by platformViewModel.kycUploading.collectAsStateWithLifecycle()

    var currentStep by remember { mutableIntStateOf(1) }
    var legalFullName by remember(profile?.uid) { mutableStateOf(application.legalFullName.ifBlank { profile?.fullName.orEmpty() }) }
    var dateOfBirth by remember { mutableStateOf(application.dateOfBirth.ifBlank { profile?.birthday.orEmpty() }) }
    var country by remember { mutableStateOf(application.country.ifBlank { "India" }) }
    var address by remember { mutableStateOf(application.address) }
    var publicName by remember(profile?.uid) { mutableStateOf(application.publicProfileName.ifBlank { profile?.fullName.orEmpty() }) }
    var selectedBadge by remember {
        mutableStateOf(
            VerificationBadgeType.fromRaw(application.requestedBadgeType, false)
                .takeIf { it != VerificationBadgeType.NONE } ?: VerificationBadgeType.BLUE
        )
    }

    var documentType by remember { mutableStateOf(application.documentType.ifBlank { "NATIONAL_ID" }) }
    var docFrontUri by remember { mutableStateOf<Uri?>(null) }
    var docBackUri by remember { mutableStateOf<Uri?>(null) }

    var pendingSelfieUri by remember { mutableStateOf<Uri?>(null) }
    var capturedSelfieUri by remember { mutableStateOf<Uri?>(null) }
    var livenessStepConfirmed by remember { mutableStateOf(false) }
    var biometricConsent by remember { mutableStateOf(false) }
    var notes by remember { mutableStateOf(application.notes) }

    val docFrontPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) docFrontUri = uri
    }
    val docBackPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) docBackUri = uri
    }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        if (success && pendingSelfieUri != null) {
            capturedSelfieUri = pendingSelfieUri
        }
    }

    fun launchLiveSelfieCamera() {
        runCatching {
            val cacheFile = File(context.cacheDir, "kyc_selfie_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", cacheFile)
            pendingSelfieUri = uri
            cameraLauncher.launch(uri)
        }.onFailure {
            Toast.makeText(context, "Camera unavailable on this device", Toast.LENGTH_SHORT).show()
        }
    }

    val cameraPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchLiveSelfieCamera()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Identity Verification", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("kyc_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Current Verification Status Tracker
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = MeetBlue)
                        Text("Verification Status: ${application.status}", fontWeight = FontWeight.Bold)
                    }
                    if (application.adminFeedback.isNotBlank()) {
                        Text("Admin Note: ${application.adminFeedback}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (application.rejectionReason.isNotBlank()) {
                        Text("Reason: ${application.rejectionReason}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            // Progress indicator across 4 applicant steps (Step 5 is Admin Verification Management)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(1 to "1. Legal", 2 to "2. Document", 3 to "3. Selfie", 4 to "4. Submit").forEach { (step, label) ->
                    FilterChip(
                        selected = currentStep == step,
                        onClick = { currentStep = step },
                        label = { Text(label, maxLines = 1) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            when (currentStep) {
                1 -> {
                    Text("Step 1: Legal Information & Badge Category", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = legalFullName,
                        onValueChange = { legalFullName = it },
                        label = { Text("Legal Full Name (as shown on ID) *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("kyc_legal_name")
                    )
                    OutlinedTextField(
                        value = dateOfBirth,
                        onValueChange = { dateOfBirth = it },
                        label = { Text("Date of Birth (YYYY-MM-DD) *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = country,
                        onValueChange = { country = it },
                        label = { Text("Country / Region *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it },
                        label = { Text("Residential / Business Address *") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = publicName,
                        onValueChange = { publicName = it },
                        label = { Text("Public Profile Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Select Requested Badge Type", fontWeight = FontWeight.SemiBold)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            VerificationBadgeType.BLUE,
                            VerificationBadgeType.GOLD,
                            VerificationBadgeType.BUSINESS,
                            VerificationBadgeType.OFFICIAL
                        ).forEach { badge ->
                            Card(
                                onClick = { selectedBadge = badge },
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (selectedBadge == badge)
                                        MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surface
                                )
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    VerificationBadgeIcon(badgeType = badge, size = 22.dp)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(badge.label, fontWeight = FontWeight.Bold)
                                        Text(badge.subtitle, style = MaterialTheme.typography.bodySmall)
                                    }
                                    RadioButton(selected = selectedBadge == badge, onClick = { selectedBadge = badge })
                                }
                            }
                        }
                    }
                    Button(
                        onClick = { currentStep = 2 },
                        enabled = legalFullName.isNotBlank() && dateOfBirth.isNotBlank() && address.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().testTag("kyc_next_step_1")
                    ) { Text("Continue to Document Upload") }
                }

                2 -> {
                    Text("Step 2: Identity Document Upload", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Uploaded strictly to private encrypted Supabase bucket (identity-verification-docs). Accessible only to authorized verification reviewers.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("NATIONAL_ID" to "Gov ID", "PASSPORT" to "Passport", "DRIVING_LICENCE" to "Driving Licence").forEach { (k, label) ->
                            FilterChip(selected = documentType == k, onClick = { documentType = k }, label = { Text(label) })
                        }
                    }
                    Button(
                        onClick = { docFrontPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        modifier = Modifier.fillMaxWidth().testTag("kyc_pick_doc_front")
                    ) {
                        Icon(Icons.Default.Badge, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (docFrontUri == null) "Upload ID Front *" else "Change ID Front ✓")
                    }
                    if (docFrontUri != null) {
                        AsyncImage(
                            model = docFrontUri,
                            contentDescription = "ID Front Preview",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(12.dp))
                        )
                    }
                    OutlinedButton(
                        onClick = { docBackPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.UploadFile, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (docBackUri == null) "Upload ID Back (Optional)" else "Change ID Back ✓")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { currentStep = 1 }, modifier = Modifier.weight(1f)) { Text("Back") }
                        Button(
                            onClick = { currentStep = 3 },
                            enabled = docFrontUri != null,
                            modifier = Modifier.weight(1f).testTag("kyc_next_step_2")
                        ) { Text("Next: Live Selfie") }
                    }
                }

                3 -> {
                    Text("Step 3: Live Face Verification & Liveness", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Card(shape = RoundedCornerShape(14.dp)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Liveness Challenge", fontWeight = FontWeight.Bold, color = MeetBlue)
                            Text("Look straight at the camera in good lighting, slowly turn slightly left, return center, and smile before capturing your live verification selfie.", style = MaterialTheme.typography.bodySmall)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = livenessStepConfirmed, onCheckedChange = { livenessStepConfirmed = it })
                                Text("I completed the guided head-turn & smile liveness check", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    Button(
                        onClick = {
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                launchLiveSelfieCamera()
                            } else {
                                cameraPermLauncher.launch(Manifest.permission.CAMERA)
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("kyc_capture_live_selfie")
                    ) {
                        Icon(Icons.Default.PhotoCamera, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (capturedSelfieUri == null) "Capture Live Selfie (Camera Only)" else "Retake Live Selfie ✓")
                    }
                    if (capturedSelfieUri != null) {
                        AsyncImage(
                            model = capturedSelfieUri,
                            contentDescription = "Captured Live Selfie",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(12.dp))
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = biometricConsent, onCheckedChange = { biometricConsent = it })
                        Text(
                            "I consent to one-time identity selfie comparison for verification review (no persistent biometric template stored).",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { currentStep = 2 }, modifier = Modifier.weight(1f)) { Text("Back") }
                        Button(
                            onClick = { currentStep = 4 },
                            enabled = capturedSelfieUri != null && livenessStepConfirmed && biometricConsent,
                            modifier = Modifier.weight(1f).testTag("kyc_next_step_3")
                        ) { Text("Review & Submit") }
                    }
                }

                4 -> {
                    Text("Step 4: Confirm & Submit Application", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Card(shape = RoundedCornerShape(14.dp)) {
                        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Legal Name: $legalFullName", fontWeight = FontWeight.SemiBold)
                            Text("Requested Badge: ${selectedBadge.label}")
                            Text("Document Type: $documentType")
                            Text("Live Selfie: Verified live capture attached")
                        }
                    }
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Additional Notability / Links (Optional)") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (kycUploading) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { currentStep = 3 }, modifier = Modifier.weight(1f), enabled = !kycUploading) { Text("Back") }
                        Button(
                            onClick = {
                                platformViewModel.submitKycApplication(
                                    legalName = legalFullName,
                                    dob = dateOfBirth,
                                    country = country,
                                    address = address,
                                    publicName = publicName,
                                    requestedBadge = selectedBadge,
                                    docType = documentType,
                                    docFrontUri = docFrontUri,
                                    docBackUri = docBackUri,
                                    selfieUri = capturedSelfieUri,
                                    livenessChallenge = "HEAD_TURN_AND_SMILE",
                                    consentAccepted = biometricConsent,
                                    notes = notes
                                )
                            },
                            enabled = !kycUploading && docFrontUri != null && capturedSelfieUri != null && biometricConsent,
                            modifier = Modifier.weight(1f).testTag("kyc_final_submit_button")
                        ) {
                            Text(if (kycUploading) "Uploading..." else "Submit Verification")
                        }
                    }
                }
            }
        }
    }
}
