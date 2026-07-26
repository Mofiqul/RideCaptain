package com.example.zippydriver.ui.screens.dashboard

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.zippydriver.data.model.RideStatus
import com.example.zippydriver.ui.components.DriverMap
import com.example.zippydriver.ui.viewmodel.ChatMessageItem
import com.example.zippydriver.ui.viewmodel.DashboardUiState
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    uiState: DashboardUiState,
    shouldCenterMap: Boolean = false,
    onMapCentered: () -> Unit = {},
    onToggleDuty: () -> Unit,
    onAcceptRide: () -> Unit,
    onDenyRide: () -> Unit,
    onStartRide: () -> Unit,
    onFinishRide: () -> Unit,
    onCancelRide: () -> Unit,
    onUpdateRideOtp: (String) -> Unit,
    onSendChatMessage: (String) -> Unit,
    onToggleChat: (Boolean) -> Unit,
    onLogout: () -> Unit,
    onNavigateToProfile: () -> Unit,
    onNavigateToHistory: () -> Unit,
    onNavigateToEarnings: () -> Unit,
    onClearToast: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    LaunchedEffect(uiState.toastMessage) {
        uiState.toastMessage?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            onClearToast()
        }
    }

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

    fun makeCall(phoneNumber: String) {
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phoneNumber"))
        context.startActivity(intent)
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                modifier = Modifier.fillMaxWidth(0.75f),
                drawerContainerColor = Color.White,
                drawerShape = RoundedCornerShape(topEnd = 0.dp, bottomEnd = 0.dp),
                drawerTonalElevation = 0.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                ) {
                    // Drawer Header
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 24.dp)
                    ) {
                        Box(modifier = Modifier.size(80.dp)) {
                            Surface(
                                modifier = Modifier.fillMaxSize(),
                                shape = CircleShape,
                                color = Color(0xFFF5F5F5)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Default.Person,
                                        contentDescription = null,
                                        modifier = Modifier.size(40.dp),
                                        tint = Color.LightGray
                                    )
                                }
                            }
                        }
                        
                        Spacer(modifier = Modifier.height(16.dp))
                        
                        Text(
                            text = uiState.driver?.name ?: "Zippy Captain",
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 24.sp
                            ),
                            color = Color(0xFF333333)
                        )
                        Text(
                            text = uiState.driver?.mobile ?: "Driver Partner",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.Gray
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 24.dp), thickness = 0.5.dp, color = Color.LightGray.copy(alpha = 0.5f))
                    Spacer(modifier = Modifier.height(16.dp))

                    // Navigation Items
                    val menuItems = listOf(
                        Triple("Profile", Icons.Default.PersonOutline, onNavigateToProfile),
                        Triple("Ride History", Icons.Default.FormatListBulleted, onNavigateToHistory),
                        Triple("Earnings", Icons.Default.Payments, onNavigateToEarnings),
                        Triple("Sign Out", Icons.AutoMirrored.Filled.ExitToApp, onLogout)
                    )

                    menuItems.forEach { (label, icon, action) ->
                        NavigationDrawerItem(
                            label = { Text(label, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium)) },
                            selected = false,
                            onClick = {
                                scope.launch { drawerState.close() }
                                action()
                            },
                            icon = { Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp)) },
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                            shape = RoundedCornerShape(8.dp),
                            colors = NavigationDrawerItemDefaults.colors(
                                selectedContainerColor = Color(0xFFF3E5F5),
                                selectedIconColor = Color(0xFF9C27B0),
                                selectedTextColor = Color(0xFF9C27B0),
                                unselectedContainerColor = Color.Transparent,
                                unselectedIconColor = Color.Gray,
                                unselectedTextColor = Color(0xFF333333)
                            )
                        )
                    }

                    Spacer(modifier = Modifier.weight(1f))
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 24.dp), thickness = 0.5.dp, color = Color.LightGray.copy(alpha = 0.5f))
                    Spacer(modifier = Modifier.height(8.dp))

                    // Footer Items
                    NavigationDrawerItem(
                        label = { Text("Tell a Friend", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium)) },
                        selected = false,
                        onClick = { scope.launch { drawerState.close() } },
                        icon = { Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(24.dp)) },
                        modifier = Modifier.padding(horizontal = 12.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = NavigationDrawerItemDefaults.colors(unselectedIconColor = Color.Gray, unselectedTextColor = Color(0xFF333333))
                    )
                    NavigationDrawerItem(
                        label = { Text("Help and Feedback", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium)) },
                        selected = false,
                        onClick = { scope.launch { drawerState.close() } },
                        icon = { Icon(Icons.Default.HelpOutline, contentDescription = null, modifier = Modifier.size(24.dp)) },
                        modifier = Modifier.padding(horizontal = 12.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = NavigationDrawerItemDefaults.colors(unselectedIconColor = Color.Gray, unselectedTextColor = Color(0xFF333333))
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = "Zippy Captain",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, color = Color.White)
                            )
                            Text(
                                text = uiState.driver?.name ?: "Loading...",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.7f)
                            )
                        }
                    },
                    actions = {
                        ConnectionStatusChip(isConnected = uiState.isConnected)
                        
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Surface(
                                modifier = Modifier.size(32.dp),
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                tonalElevation = 2.dp
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = uiState.driver?.name?.take(1)?.uppercase() ?: "Z",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.primary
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
                    shouldCenter = shouldCenterMap,
                    onCentered = onMapCentered,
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
                        .padding(16.dp)
                        .imePadding(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // New Ride Request Card
                    uiState.pendingRequest?.let { request ->
                        RideRequestCard(
                            request = request,
                            onAccept = onAcceptRide,
                            onDeny = onDenyRide,
                            onNavigate = {
                                val coords = request.origin.location.coordinates
                                openNavigation(coords[1], coords[0])
                            },
                            isConnected = uiState.isConnected,
                            isActionInProgress = uiState.isActionInProgress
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
                            },
                            onCallRider = { ride.rider?.mobile?.let { makeCall(it) } },
                            onOpenChat = { onToggleChat(true) },
                            isConnected = uiState.isConnected,
                            isActionInProgress = uiState.isActionInProgress
                        )
                    }

                    // Duty toggle at the bottom
                    if (uiState.activeRide == null && uiState.pendingRequest == null) {
                        DutyStatusCard(
                            isOnDuty = uiState.isOnDuty,
                            onToggleDuty = onToggleDuty,
                            isActionInProgress = uiState.isActionInProgress
                        )
                    }
                }

                // Chat Dialog
                if (uiState.isChatOpen) {
                    ChatDialog(
                        messages = uiState.chatMessages,
                        onSendMessage = onSendChatMessage,
                        onClose = { onToggleChat(false) }
                    )
                }
            }
        }
    }
}

@Composable
fun ChatDialog(
    messages: List<ChatMessageItem>,
    onSendMessage: (String) -> Unit,
    onClose: () -> Unit
) {
    var textValue by remember { mutableStateOf("") }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Default.Close, "Close")
                    }
                    Text(
                        "Chat with Rider",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Messages
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    reverseLayout = true
                ) {
                    items(messages.reversed()) { message ->
                        val isDriver = message.sender == "driver"
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalAlignment = if (isDriver) Alignment.End else Alignment.Start
                        ) {
                            Surface(
                                color = if (isDriver) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(
                                    topStart = 16.dp,
                                    topEnd = 16.dp,
                                    bottomStart = if (isDriver) 16.dp else 0.dp,
                                    bottomEnd = if (isDriver) 0.dp else 16.dp
                                )
                            ) {
                                Text(
                                    text = message.content,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    color = if (isDriver) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }
                    }
                }

                // Input Area
                Surface(
                    tonalElevation = 2.dp,
                    shadowElevation = 8.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .imePadding()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp)
                            .padding(top = 12.dp, bottom = 64.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = textValue,
                            onValueChange = { textValue = it },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text("Type a message...") },
                            maxLines = 3,
                            shape = RoundedCornerShape(24.dp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = {
                                if (textValue.isNotBlank()) {
                                    onSendMessage(textValue)
                                    textValue = ""
                                }
                            })
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        IconButton(
                            onClick = {
                                if (textValue.isNotBlank()) {
                                    onSendMessage(textValue)
                                    textValue = ""
                                }
                            },
                            colors = IconButtonDefaults.iconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer
                            ),
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, "Send")
                        }
                    }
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
    onNavigate: () -> Unit,
    isConnected: Boolean = true,
    isActionInProgress: Boolean = false
) {
    val context = LocalContext.current
    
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
                    onClick = {
                        if (!isConnected) {
                            Toast.makeText(context, "Connection lost. Try again later.", Toast.LENGTH_SHORT).show()
                            return@OutlinedButton
                        }
                        if (isActionInProgress) return@OutlinedButton
                        onDeny()
                    },
                    modifier = Modifier.weight(1f).height(56.dp),
                    shape = RoundedCornerShape(16.dp),
                    enabled = !isActionInProgress
                ) {
                    Text("Decline")
                }
                Button(
                    onClick = {
                        if (!isConnected) {
                            Toast.makeText(context, "Connection lost. Try again later.", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        if (isActionInProgress) return@Button
                        onAccept()
                    },
                    modifier = Modifier.weight(2f).height(56.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50)),
                    enabled = !isActionInProgress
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
    onNavigateDrop: () -> Unit,
    onCallRider: () -> Unit,
    onOpenChat: () -> Unit,
    isConnected: Boolean = true,
    isActionInProgress: Boolean = false
) {
    val context = LocalContext.current
    val isPending = ride.status == RideStatus.ACCEPTED || ride.status == RideStatus.ARRIVED || ride.status == RideStatus.PENDING
    
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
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

            HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp).alpha(0.5f))
            
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Payment, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("₹${ride.fare}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                }
                
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalIconButton(
                        onClick = onOpenChat,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer
                        )
                    ) {
                        Icon(Icons.Default.Chat, "Chat")
                    }
                    
                    FilledTonalIconButton(
                        onClick = onCallRider,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = Color(0xFFE8F5E9),
                            contentColor = Color(0xFF2E7D32)
                        )
                    ) {
                        Icon(Icons.Default.Call, "Call")
                    }
                }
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
                        onClick = {
                            if (!isConnected) {
                                Toast.makeText(context, "Connection lost. Try again later.", Toast.LENGTH_SHORT).show()
                                return@OutlinedButton
                            }
                            if (isActionInProgress) return@OutlinedButton
                            onCancel()
                        },
                        modifier = Modifier.weight(1f).height(52.dp),
                        shape = RoundedCornerShape(12.dp),
                        enabled = !isActionInProgress
                    ) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = {
                            if (!isConnected) {
                                Toast.makeText(context, "Connection lost. Try again later.", Toast.LENGTH_SHORT).show()
                                return@Button
                            }
                            if (isActionInProgress) return@Button
                            onStart()
                        },
                        modifier = Modifier.weight(1.5f).height(52.dp),
                        enabled = otpValue.length >= 4 && !isActionInProgress,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Start Trip", fontWeight = FontWeight.Bold)
                    }
                } else {
                    Button(
                        onClick = {
                            if (!isConnected) {
                                Toast.makeText(context, "Connection lost. Try again later.", Toast.LENGTH_SHORT).show()
                                return@Button
                            }
                            if (isActionInProgress) return@Button
                            onFinish()
                        },
                        modifier = Modifier.fillMaxWidth().height(56.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50)),
                        enabled = !isActionInProgress
                    ) {
                        Text("Complete Ride", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun DutyStatusCard(isOnDuty: Boolean, onToggleDuty: () -> Unit, isActionInProgress: Boolean = false) {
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
                shape = RoundedCornerShape(16.dp),
                enabled = !isActionInProgress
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
