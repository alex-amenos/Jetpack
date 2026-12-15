package com.alxnophis.jetpack.location.tracker.ui.composable

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.LocationManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.locationbutton.compose.LocationButton
import androidx.core.locationbutton.compose.LocationButtonTextType
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.alxnophis.jetpack.core.ui.theme.AppTheme
import com.alxnophis.jetpack.core.ui.theme.mediumPadding
import com.alxnophis.jetpack.kotlin.constants.ZERO_DOUBLE
import com.alxnophis.jetpack.location.tracker.R
import com.alxnophis.jetpack.location.tracker.ui.composable.provider.UserLocationPreviewProvider
import com.alxnophis.jetpack.location.tracker.ui.contract.LocationTrackerUiEvent
import com.alxnophis.jetpack.location.tracker.ui.contract.LocationTrackerUiState
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.CameraMoveStartedReason
import com.google.maps.android.compose.CameraPositionState
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.MarkerComposable
import com.google.maps.android.compose.rememberCameraPositionState
import com.google.maps.android.compose.rememberUpdatedMarkerState
import kotlinx.coroutines.launch

private const val DEFAULT_ZOOM_IN = 14f
private const val DEFAULT_ZOOM_OUT = 3f
private val LOCATION_BUTTON_SIZE = 64.dp
private val LOCATION_BUTTON_CORNER_RADIUS = LOCATION_BUTTON_SIZE / 2

private enum class LocationRationale {
    PermissionDenied,
    DeviceLocationOff,
}

private fun CameraPositionState.followZoom(): Float = if (position.zoom > DEFAULT_ZOOM_OUT) position.zoom else DEFAULT_ZOOM_IN

@SuppressLint("WrongConstant")
@Composable
private fun rememberIsLocationEnabled(): Boolean {
    val context = LocalContext.current.applicationContext
    var isEnabled by remember {
        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        mutableStateOf(LocationManagerCompat.isLocationEnabled(locationManager))
    }
    DisposableEffect(context) {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context?,
                    intent: Intent?,
                ) {
                    if (intent?.action == LocationManager.PROVIDERS_CHANGED_ACTION) {
                        val locationManager = context?.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
                        if (locationManager != null) {
                            isEnabled = LocationManagerCompat.isLocationEnabled(locationManager)
                        }
                    }
                }
            }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(LocationManager.PROVIDERS_CHANGED_ACTION),
            ContextCompat.RECEIVER_EXPORTED,
        )
        onDispose {
            context.unregisterReceiver(receiver)
        }
    }
    return isEnabled
}

@Composable
internal fun LocationTrackerScreen(
    uiState: LocationTrackerUiState,
    onBack: () -> Unit = {},
    onEvent: (LocationTrackerUiEvent) -> Unit = {},
) {
    val context = LocalContext.current
    val isDeviceLocationEnabled = rememberIsLocationEnabled()
    var isPermissionGranted by remember {
        mutableStateOf(context.hasLocationPermission())
    }
    LaunchedEffect(isPermissionGranted, isDeviceLocationEnabled) {
        if (!isPermissionGranted || !isDeviceLocationEnabled) {
            onEvent(LocationTrackerUiEvent.LocationAccessRevoked)
        } else {
            onEvent(LocationTrackerUiEvent.LocationAccessGranted)
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        isPermissionGranted = context.hasLocationPermission()
    }

    BackHandler {
        onEvent(LocationTrackerUiEvent.StopTrackingRequested)
        onBack()
    }

    AppTheme {
        MapComposable(
            uiState = uiState,
            isDeviceLocationEnabled = isDeviceLocationEnabled,
            onEvent = onEvent,
            onLocationPermissionResult = { isGranted ->
                isPermissionGranted = isGranted || context.hasLocationPermission()
            },
            modifier = Modifier.fillMaxSize(),
            onBack = onBack,
        )
    }
}

@SuppressLint("RememberScopeForInit")
@Composable
private fun MapComposable(
    uiState: LocationTrackerUiState,
    isDeviceLocationEnabled: Boolean,
    onEvent: (LocationTrackerUiEvent) -> Unit,
    onLocationPermissionResult: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onBack: () -> Unit = {},
) {
    val isInspectionMode = LocalInspectionMode.current
    val isLocationActive = isDeviceLocationEnabled && uiState.hasLocationAccess
    val locationData =
        remember(uiState.userLocationData, uiState.lastKnownLocationData) {
            uiState.userLocationData ?: uiState.lastKnownLocationData
        }
    val position =
        remember(locationData) {
            locationData?.let { LatLng(it.latitude, it.longitude) } ?: LatLng(ZERO_DOUBLE, ZERO_DOUBLE)
        }
    val initialZoom = if (isLocationActive) DEFAULT_ZOOM_IN else DEFAULT_ZOOM_OUT
    val cameraPositionState =
        rememberCameraPositionState {
            this.position = CameraPosition.fromLatLngZoom(position, initialZoom)
        }
    val mapProperties = remember { MapProperties(isMyLocationEnabled = false) }
    val mapUiSettings =
        remember {
            MapUiSettings(
                myLocationButtonEnabled = false,
                mapToolbarEnabled = false,
                zoomControlsEnabled = false,
            )
        }

    // Stop following if user drags map
    LaunchedEffect(cameraPositionState.isMoving) {
        if (cameraPositionState.isMoving && cameraPositionState.cameraMoveStartedReason == CameraMoveStartedReason.GESTURE &&
            uiState.isFollowingUser
        ) {
            onEvent(LocationTrackerUiEvent.MapDraggedByGesture)
        }
    }
    // Update camera position when location changes
    LaunchedEffect(position, uiState.isFollowingUser) {
        if (uiState.isFollowingUser && isLocationActive) {
            val currentLatLng = cameraPositionState.position.target
            if (currentLatLng.latitude != position.latitude || currentLatLng.longitude != position.longitude) {
                cameraPositionState.animate(CameraUpdateFactory.newLatLngZoom(position, cameraPositionState.followZoom()))
            }
        }
    }
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    val currentIsDeviceLocationEnabled by rememberUpdatedState(isDeviceLocationEnabled)
    var rationale by rememberSaveable { mutableStateOf<LocationRationale?>(null) }
    rationale?.let { currentRationale ->
        LocationRationaleDialog(
            rationale = currentRationale,
            onConfirm = {
                rationale = null
                if (currentRationale == LocationRationale.DeviceLocationOff) {
                    context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                }
            },
            onDismiss = { rationale = null },
        )
    }
    Box(modifier) {
        if (isInspectionMode) {
            FakeMapComposable(
                hasLocationData = locationData != null,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            GoogleMap(
                modifier = Modifier.fillMaxSize(),
                cameraPositionState = cameraPositionState,
                properties = mapProperties,
                uiSettings = mapUiSettings,
                contentPadding = WindowInsets.safeDrawing.asPaddingValues(),
            ) {
                if (locationData != null) {
                    val markerState = rememberUpdatedMarkerState(position = position)
                    MarkerComposable(
                        tag = "user_location_marker",
                        state = markerState,
                        title = stringResource(id = R.string.location_tracker_current_location),
                        snippet = "${locationData.latitude}, ${locationData.longitude}",
                    ) {
                        UserLocationMarkerContent()
                    }
                }
            }
        }
        GoBackIconButton(
            modifier =
                Modifier
                    .align(Alignment.TopStart)
                    .padding(mediumPadding)
                    .padding(WindowInsets.safeDrawing.asPaddingValues())
                    .size(48.dp),
            onGoBack = {
                onEvent(LocationTrackerUiEvent.StopTrackingRequested)
                onBack()
            },
        )
        if (!isInspectionMode) {
            Box(
                modifier =
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(mediumPadding)
                        .padding(WindowInsets.safeDrawing.asPaddingValues()),
            ) {
                LocationButton(
                    onPermissionResult = { isGranted ->
                        onLocationPermissionResult(isGranted)
                        if (!isGranted) {
                            rationale = LocationRationale.PermissionDenied
                        } else if (!currentIsDeviceLocationEnabled) {
                            rationale = LocationRationale.DeviceLocationOff
                        } else {
                            onEvent(LocationTrackerUiEvent.FollowUserClicked)
                            if (locationData != null) {
                                coroutineScope.launch {
                                    cameraPositionState.animate(CameraUpdateFactory.newLatLngZoom(position, cameraPositionState.followZoom()))
                                }
                            }
                        }
                    },
                    textType = LocationButtonTextType.None,
                    cornerRadius = LOCATION_BUTTON_CORNER_RADIUS,
                    pressedCornerRadius = LOCATION_BUTTON_CORNER_RADIUS,
                    modifier = Modifier.size(LOCATION_BUTTON_SIZE),
                )
            }
        }
    }
}

@Composable
private fun LocationRationaleDialog(
    rationale: LocationRationale,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isDeviceLocationOff = rationale == LocationRationale.DeviceLocationOff
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text =
                    stringResource(
                        if (isDeviceLocationOff) {
                            R.string.location_tracker_location_disabled_title
                        } else {
                            R.string.location_tracker_permissions_rationale_title
                        },
                    ),
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Text(
                text =
                    stringResource(
                        if (isDeviceLocationOff) {
                            R.string.location_tracker_location_disabled_description
                        } else {
                            R.string.location_tracker_permissions_rationale_description
                        },
                    ),
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = {
            if (isDeviceLocationOff) {
                TextButton(onClick = onConfirm) {
                    Text(text = stringResource(R.string.location_tracker_location_disabled_accept))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.location_tracker_rationale_dismiss))
            }
        },
    )
}

@PreviewLightDark
@Composable
private fun LocationRationaleDialogPreview(
    @PreviewParameter(LocationRationalePreviewProvider::class) rationale: LocationRationale,
) {
    AppTheme {
        LocationRationaleDialog(
            rationale = rationale,
            onConfirm = {},
            onDismiss = {},
        )
    }
}

private class LocationRationalePreviewProvider : PreviewParameterProvider<LocationRationale> {
    override val values: Sequence<LocationRationale> = LocationRationale.entries.asSequence()
}

@Composable
private fun UserLocationMarkerContent(modifier: Modifier = Modifier) {
    Box(
        modifier =
            modifier
                .size(16.dp)
                .background(
                    color = Color(0xFF4285F4),
                    shape = CircleShape,
                ).border(
                    width = 2.dp,
                    color = Color.White,
                    shape = CircleShape,
                ),
    )
}

@Composable
private fun GoBackIconButton(
    onGoBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    IconButton(
        colors = IconButtonDefaults.iconButtonColors(containerColor = Color.White),
        modifier = modifier,
        onClick = onGoBack,
    ) {
        Icon(
            painter = painterResource(id = com.alxnophis.jetpack.core.R.drawable.ic_arrow_back),
            contentDescription = stringResource(id = R.string.location_tracker_cd_go_back),
            tint = Color.Black,
            modifier = Modifier.size(28.dp),
        )
    }
}

@Composable
private fun FakeMapComposable(
    hasLocationData: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        Image(
            painter = painterResource(id = R.drawable.ic_location_tracker_map_placeholder),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        if (hasLocationData) {
            UserLocationMarkerContent(
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

@PreviewLightDark
@Composable
private fun MapComposablePreview(
    @PreviewParameter(UserLocationPreviewProvider::class) uiState: LocationTrackerUiState,
) {
    MapComposable(
        uiState = uiState,
        isDeviceLocationEnabled = uiState.hasLocationAccess,
        modifier = Modifier.fillMaxSize(),
        onEvent = {},
        onLocationPermissionResult = {},
    )
}
