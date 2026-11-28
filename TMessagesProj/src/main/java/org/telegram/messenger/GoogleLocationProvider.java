package org.telegram.messenger;

import android.annotation.SuppressLint;
import android.content.Context;
import android.location.Location;
import android.os.Bundle;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;

import com.google.android.gms.common.ConnectionResult;
import com.google.android.gms.common.GoogleApiAvailability;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.common.api.GoogleApiClient;
import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.LocationSettingsRequest;
import com.google.android.gms.location.LocationSettingsStatusCodes;
import com.google.android.gms.location.SettingsClient;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.ILocationServiceProvider;

import java.util.HashMap;

@SuppressLint("MissingPermission")
public class GoogleLocationProvider implements ILocationServiceProvider {
    private FusedLocationProviderClient locationProviderClient;
    private SettingsClient settingsClient;
    private Boolean hasServices;
    // the client removes updates by the callback instance, so keep the one registered for each listener
    private final HashMap<ILocationListener, LocationCallback> callbacks = new HashMap<>();

    @Override
    public synchronized void init(Context context) {
        Context appContext = context != null ? context.getApplicationContext() : null;
        if (appContext == null) {
            appContext = ApplicationLoader.applicationContext;
        }
        if (appContext == null) {
            return;
        }
        locationProviderClient = LocationServices.getFusedLocationProviderClient(appContext);
        settingsClient = LocationServices.getSettingsClient(appContext);
    }

    private synchronized boolean ensureClient() {
        if (locationProviderClient == null || settingsClient == null) {
            try {
                init(ApplicationLoader.applicationContext);
            } catch (Throwable e) {
                FileLog.e(e);
            }
        }
        return locationProviderClient != null && settingsClient != null;
    }

    @Override
    public ILocationRequest onCreateLocationRequest() {
        return new GoogleLocationRequest(LocationRequest.create());
    }

    @Override
    public void getLastLocation(Consumer<Location> callback) {
        if (!ensureClient()) {
            callback.accept(null);
            return;
        }
        try {
            locationProviderClient.getLastLocation().addOnCompleteListener(task -> {
                Location location = null;
                if (task.isSuccessful()) {
                    try {
                        location = task.getResult();
                    } catch (Throwable e) {
                        FileLog.e(e);
                    }
                } else if (task.getException() != null) {
                    FileLog.e(task.getException());
                }
                callback.accept(location);
            });
        } catch (Throwable e) {
            FileLog.e(e);
            callback.accept(null);
        }
    }

    @Override
    public synchronized void requestLocationUpdates(ILocationRequest request, ILocationListener locationListener) {
        if (!ensureClient()) {
            throw new IllegalStateException("Fused location client is unavailable");
        }
        final LocationCallback oldCallback = callbacks.remove(locationListener);
        if (oldCallback != null) {
            locationProviderClient.removeLocationUpdates(oldCallback);
        }
        final LocationCallback callback = new LocationCallback() {
            @Override
            public void onLocationResult(@NonNull LocationResult locationResult) {
                Location location = locationResult.getLastLocation();
                if (location != null) {
                    locationListener.onLocationChanged(location);
                }
            }
        };
        locationProviderClient.requestLocationUpdates(((GoogleLocationRequest) request).request, callback, Looper.getMainLooper());
        callbacks.put(locationListener, callback);
    }

    @Override
    public synchronized void removeLocationUpdates(ILocationListener locationListener) {
        final LocationCallback callback = callbacks.remove(locationListener);
        if (callback != null && locationProviderClient != null) {
            try {
                locationProviderClient.removeLocationUpdates(callback);
            } catch (Throwable e) {
                FileLog.e(e);
            }
        }
    }

    @Override
    public void checkLocationSettings(ILocationRequest request, Consumer<Integer> callback) {
        if (!ensureClient()) {
            callback.accept(STATUS_SETTINGS_CHANGE_UNAVAILABLE);
            return;
        }
        LocationSettingsRequest.Builder builder = new LocationSettingsRequest.Builder().addLocationRequest(((GoogleLocationRequest) request).request);

        settingsClient.checkLocationSettings(builder.build()).addOnCompleteListener(task -> {
            try {
                task.getResult(ApiException.class);
                callback.accept(STATUS_SUCCESS);
            } catch (ApiException exception) {
                switch (exception.getStatusCode()) {
                    case LocationSettingsStatusCodes.RESOLUTION_REQUIRED:
                        callback.accept(STATUS_RESOLUTION_REQUIRED);
                        break;
                    default:
                        callback.accept(STATUS_SETTINGS_CHANGE_UNAVAILABLE);
                        break;
                }
            } catch (Throwable e) {
                FileLog.e(e);
                callback.accept(STATUS_SETTINGS_CHANGE_UNAVAILABLE);
            }
        });
    }

    @Override
    public IMapApiClient onCreateLocationServicesAPI(Context context, IAPIConnectionCallbacks connectionCallbacks, IAPIOnConnectionFailedListener failedListener) {
        return new GoogleApiClientImpl(new GoogleApiClient.Builder(ApplicationLoader.applicationContext)
                .addApi(LocationServices.API)
                .addConnectionCallbacks(new GoogleApiClient.ConnectionCallbacks() {
                    @Override
                    public void onConnected(@Nullable Bundle bundle) {
                        connectionCallbacks.onConnected(bundle);
                    }

                    @Override
                    public void onConnectionSuspended(int i) {
                        connectionCallbacks.onConnectionSuspended(i);
                    }
                })
                .addOnConnectionFailedListener(connectionResult -> failedListener.onConnectionFailed())
                .build());
    }

    @Override
    public boolean checkServices() {
        if (hasServices == null) {
            try {
                hasServices = ApplicationLoader.applicationContext != null &&
                        GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(ApplicationLoader.applicationContext) == ConnectionResult.SUCCESS;
            } catch (Throwable e) {
                FileLog.e(e);
                hasServices = false;
            }
        }
        return hasServices && ensureClient();
    }

    public final static class GoogleLocationRequest implements ILocationRequest {
        private LocationRequest request;

        private GoogleLocationRequest(LocationRequest request) {
            this.request = request;
        }

        @Override
        public void setPriority(int priority) {
            int outPriority;
            switch (priority) {
                default:
                case PRIORITY_HIGH_ACCURACY:
                    outPriority = LocationRequest.PRIORITY_HIGH_ACCURACY;
                    break;
                case PRIORITY_BALANCED_POWER_ACCURACY:
                    outPriority = LocationRequest.PRIORITY_BALANCED_POWER_ACCURACY;
                    break;
                case PRIORITY_LOW_POWER:
                    outPriority = LocationRequest.PRIORITY_LOW_POWER;
                    break;
                case PRIORITY_NO_POWER:
                    outPriority = LocationRequest.PRIORITY_NO_POWER;
                    break;
            }
            request.setPriority(outPriority);
        }

        @Override
        public void setInterval(long interval) {
            request.setInterval(interval);
        }

        @Override
        public void setFastestInterval(long interval) {
            request.setFastestInterval(interval);
        }
    }

    public final static class GoogleApiClientImpl implements IMapApiClient {
        private GoogleApiClient apiClient;

        private GoogleApiClientImpl(GoogleApiClient apiClient) {
            this.apiClient = apiClient;
        }

        @Override
        public void connect() {
            apiClient.connect();
        }

        @Override
        public void disconnect() {
            apiClient.disconnect();
        }
    }
}
