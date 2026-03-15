package com.example.zippydriver.ui.screens.dashboard

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Payment
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.zippydriver.data.model.RideStatus
import com.example.zippydriver.ui.components.DriverMap
import com.example.zippydriver.ui.viewmodel.DashboardUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    uiState: DashboardUiState,
    onToggleDuty: () -> Unit,
    onAcceptRide: () -> Unit,
    onDenyRide: () -> Unit,
    onStartRide: () -> Unit,
    onFinishRide: () -> Unit,
    onCancelRide: () -> Unit,
    onUpdateRideOtp: (String) -> Unit,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    fun openNavigation(lat: Double, lng: Double) {
        val uri = Uri.parse("google.navigation:q=$lat,$lng")
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage("com.google.android.apps.maps")
        }
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$lat,$lng"))
            context.startActivity(webIntent)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Zippy Captain",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = uiState.driver?.name ?: "Loading...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    ConnectionStatusChip(isConnected = uiState.isConnected)
                    IconButton(onClick = onLogout) {
                        Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = "Logout")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)
                )
            )
        },
        modifier = modifier
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            DriverMap(
                position = uiState.position,
                isTracking = uiState.isTracking,
                pickupLocation = uiState.pickupLocation,
                destinationLocation = uiState.destinationLocation,
                rideStatus = uiState.activeRide?.status ?: if (uiState.pendingRequest != null) RideStatus.REQUESTED else null,
                modifier = Modifier.fillMaxSize()
            )

            // GPS Accuracy Overlay
            if (uiState.isTracking && uiState.position != null) {
                GpsAccuracyOverlay(accuracy = uiState.position.accuracy?.toInt() ?: 0)
            }

            // Bottom controls overlay
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Error banner
                AnimatedVisibility(visible = uiState.error.isNotEmpty()) {
                    ErrorBanner(message = uiState.error)
                }

                // New Ride Request Card
                uiState.pendingRequest?.let { request ->
                    RideRequestCard(
                        request = request,
                        onAccept = onAcceptRide,
                        onDeny = onDenyRide,
                        onNavigate = {
                            val coords = request.origin.location.coordinates
                            openNavigation(coords[1], coords[0])
                        }
                    )
                }

                // Active Ride Card
                uiState.activeRide?.let { ride ->
                    ActiveRideCard(
                        ride = ride,
                        otpValue = uiState.rideOtp,
                        onUpdateOtp = onUpdateRideOtp,
                        onStart = onStartRide,
                        onFinish = onFinishRide,
                        onCancel = onCancelRide,
                        onNavigatePickup = {
                            val coords = ride.origin.location.coordinates
                            openNavigation(coords[1], coords[0])
                        },
                        onNavigateDrop = {
                            val coords = ride.destination.location.coordinates
                            openNavigation(coords[1], coords[0])
                        }
                    )
                }

                // Duty toggle at the bottom
                if (uiState.activeRide == null && uiState.pendingRequest == null) {
                    DutyStatusCard(
                        isOnDuty = uiState.isOnDuty,
                        onToggleDuty = onToggleDuty
                    )
                }
            }
        }
    }
}

@Composable
fun ConnectionStatusChip(isConnected: Boolean) {
    Surface(
        color = if (isConnected) Color(0xFFE8F5E9) else Color(0xFFFFEBEE),
        shape = CircleShape,
        modifier = Modifier.padding(end = 8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (isConnected) Color(0xFF4CAF50) else Color(0xFFF44336))
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = if (isConnected) "Live" else "Offline",
                style = MaterialTheme.typography.labelMedium,
                color = if (isConnected) Color(0xFF2E7D32) else Color(0xFFC62828),
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
fun GpsAccuracyOverlay(accuracy: Int) {
    Surface(
        modifier = Modifier
            .padding(16.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
        shape = RoundedCornerShape(12.dp),
        tonalElevation = 4.dp,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Default.GpsFixed,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = if (accuracy < 20) Color(0xFF4CAF50) else Color(0xFFFFA000)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "GPS: ±${accuracy}m",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium)
            )
        }
    }
}

@Composable
fun ErrorBanner(message: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = message,
            modifier = Modifier.padding(16.dp),
            color = MaterialTheme.colorScheme.onErrorContainer,
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

@Composable
fun RideRequestCard(
    request: com.example.zippydriver.data.model.RideRequest,
    onAccept: () -> Unit,
    onDeny: () -> Unit,
    onNavigate: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        "Incoming Request",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
                    )
                    Text(
                        "₹${request.fare ?: 0}",
                        style = MaterialTheme.typography.headlineLarge.copy(
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-1).sp
                        ),
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                FilledTonalIconButton(
                    onClick = onNavigate,
                    modifier = Modifier.size(56.dp),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.1f)
                    )
                ) {
                    Icon(Icons.Default.Navigation, "Navigate", modifier = Modifier.size(28.dp))
                }
            }
            
            Spacer(modifier = Modifier.height(16.dp))
            
            LocationInfoRow(icon = Icons.Default.LocationOn, label = "Pickup", address = request.origin.placeName, color = Color(0xFF4CAF50))
            Spacer(modifier = Modifier.height(8.dp))
            LocationInfoRow(icon = Icons.Default.Navigation, label = "Drop-off", address = request.destination.placeName, color = Color(0xFF2196F3))

            Spacer(modifier = Modifier.height(20.dp))
            
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = onDeny,
                    modifier = Modifier.weight(1f).height(56.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text("Decline")
                }
                Button(
                    onClick = onAccept,
                    modifier = Modifier.weight(2f).height(56.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50))
                ) {
                    Text("ACCEPT RIDE", fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                }
            }
        }
    }
}

@Composable
fun ActiveRideCard(
    ride: com.example.zippydriver.data.model.Ride,
    otpValue: String,
    onUpdateOtp: (String) -> Unit,
    onStart: () -> Unit,
    onFinish: () -> Unit,
    onCancel: () -> Unit,
    onNavigatePickup: () -> Unit,
    onNavigateDrop: () -> Unit
) {
    val isPending = ride.status == RideStatus.ACCEPTED || ride.status == RideStatus.ARRIVED || ride.status == RideStatus.PENDING
    
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (isPending) "Go to Pickup" else "Ongoing Trip",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        if (isPending) ride.origin.placeName else ride.destination.placeName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2
                    )
                }
                
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalIconButton(
                        onClick = if (isPending) onNavigatePickup else onNavigateDrop,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = if (isPending) Color(0xFFE8F5E9) else Color(0xFFE3F2FD),
                            contentColor = if (isPending) Color(0xFF2E7D32) else Color(0xFF1565C0)
                        )
                    ) {
                        Icon(if (isPending) Icons.Default.LocationOn else Icons.Default.Navigation, null)
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp).alpha(0.5f))
            
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Payment, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("₹${ride.fare}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
            }
            
            if (isPending) {
                Spacer(modifier = Modifier.height(16.dp))
                OutlinedTextField(
                    value = otpValue,
                    onValueChange = onUpdateOtp,
                    label = { Text("Enter Start OTP") },
                    placeholder = { Text("6-digit code") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
            }
            
            Spacer(modifier = Modifier.height(20.dp))
            
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (isPending) {
                    OutlinedButton(
                        onClick = onCancel, 
                        modifier = Modifier.weight(1f).height(52.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = onStart, 
                        modifier = Modifier.weight(1.5f).height(52.dp),
                        enabled = otpValue.length >= 4,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Start Trip", fontWeight = FontWeight.Bold)
                    }
                } else {
                    Button(
                        onClick = onFinish, 
                        modifier = Modifier.fillMaxWidth().height(56.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50))
                    ) {
                        Text("Complete Ride", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun DutyStatusCard(isOnDuty: Boolean, onToggleDuty: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val buttonColor = if (isOnDuty) MaterialTheme.colorScheme.error else Color(0xFF4CAF50)
            
            Button(
                onClick = onToggleDuty,
                colors = ButtonDefaults.buttonColors(containerColor = buttonColor),
                modifier = Modifier.fillMaxWidth().height(56.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text(
                    if (isOnDuty) "GO OFF DUTY" else "GO ON DUTY",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold)
                )
            }
            
            if (isOnDuty) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val infiniteTransition = rememberInfiniteTransition(label = "duty_pulse")
                    val alpha by infiniteTransition.animateFloat(
                        initialValue = 0.4f,
                        targetValue = 1f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(1000),
                            repeatMode = RepeatMode.Reverse
                        ),
                        label = "pulse_alpha"
                    )
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .alpha(alpha)
                            .background(Color(0xFF4CAF50))
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "You are currently online and receiving requests",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun LocationInfoRow(icon: ImageVector, label: String, address: String, color: Color) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(icon, null, tint = color, modifier = Modifier.size(18.dp).padding(top = 2.dp))
        Spacer(modifier = Modifier.width(12.dp))
        Column {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(address, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
        }
    }
}
