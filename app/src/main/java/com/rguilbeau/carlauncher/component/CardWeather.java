package com.rguilbeau.carlauncher.component;

import android.annotation.SuppressLint;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.database.ContentObserver;
import android.graphics.Paint;
import android.graphics.Rect;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.TouchDelegate;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.rguilbeau.carlauncher.R;
import com.rguilbeau.carlauncher.component.button_strategy.DayNightStrategy;
import com.rguilbeau.carlauncher.manager.PermissionManager;
import com.rguilbeau.carlauncher.service.telemetry.TelemetryService;
import com.rguilbeau.carlauncher.utils.prefskey.PerfsKey;
import com.rguilbeau.carlauncher.utils.log.CarLog;

import org.json.JSONObject;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Composant d'interface utilisateur autonome gérant l'affichage de la météo.
 * <p>
 * Ce composant gère sa propre géolocalisation, met en cache la dernière position connue
 * pour un démarrage instantané, et s'abonne intelligemment aux événements réseau et GPS
 * afin d'optimiser la batterie et le volume de requêtes.
 * </p>
 * <p>
 * La température affichée n'est pas celle de la météo mais la température extérieure mesurée par
 * le véhicule, lue via le {@link TelemetryService}. Tant qu'aucune valeur n'a été reçue, le texte
 * par défaut du layout ({@code --°C}) est conservé.
 * </p>
 *
 * @author rguilbeau
 */
@SuppressLint("SetTextI18n")
public class CardWeather extends FrameLayout implements Runnable {

    /**
     * Tag d'identification utilisé pour les journaux d'erreurs et de débogage (Logcat).
     */
    private static final String TAG = "CardWeather";

    /**
     * Intervalle de rafraîchissement régulier des données météo en millisecondes (10 minutes).
     */
    private static final long REFRESH_INTERVAL_MS = 600000L;

    /**
     * Haut des chiffres au-dessus de la ligne de base, en em (compteur_407.ttf : 1568 / 2048).
     */
    private static final float DIGIT_TOP_EM = 1568f / 2048f;

    /**
     * Débord des chiffres arrondis (0, 3, 6...) sous la ligne de base, en em (32 / 2048).
     */
    private static final float DIGIT_BOTTOM_EM = 32f / 2048f;

    /**
     * Marge gardée au-dessus et au-dessous des chiffres de l'heure, en dp.
     */
    private static final int CLOCK_DIGIT_MARGIN_DP = 1;

    /**
     * Heure de la carte.
     */
    private final TextView txtClock;

    /**
     * Composant visuel affichant la température extérieure du véhicule en °C.
     */
    private final TextView txtWeatherTemp;

    /**
     * Composant visuel affichant l'icône représentant l'état météorologique.
     */
    private final ImageView imageViewWeatherIcon;

    /**
     * Bloc de statut (icône + texte) affiché à la place de l'icône météo tant qu'aucune météo
     * n'est disponible (recherche GPS, attente réseau, permission manquante).
     */
    private final View layoutWeatherStatus;

    /**
     * Icône du statut météo.
     */
    private final ImageView imgWeatherStatus;

    /**
     * Texte du statut météo.
     */
    private final TextView txtWeatherStatus;

    /**
     * Icône « Jour » de l'interrupteur de luminosité.
     */
    private final ImageView btnDay;

    /**
     * Icône « Nuit » de l'interrupteur de luminosité.
     */
    private final ImageView btnNight;

    /**
     * Interrupteur de luminosité : un appui n'importe où dessus bascule Jour ↔ Nuit.
     */
    private final View toggleDayNight;

    /**
     * Pastille de l'interrupteur, qui glisse sous l'icône du mode courant.
     */
    private final View toggleDayNightThumb;

    /**
     * Marge ajoutée autour de l'interrupteur pour la zone d'appui (cible facile en roulant), en dp.
     */
    private static final int TOGGLE_TOUCH_SLOP_DP = 24;

    /**
     * Mode affiché par l'interrupteur (null avant le premier affichage), pour n'animer la
     * pastille qu'au changement.
     */
    private Boolean shownDay;

    private final Rect toggleTouchRect = new Rect();

    /**
     * Observe la luminosité système, qui peut changer sans nous (la tablette la règle selon les
     * phares), pour garder le sélecteur Jour/Nuit à jour.
     */
    private final ContentObserver brightnessObserver = new ContentObserver(new Handler(Looper.getMainLooper())) {
        @Override
        public void onChange(boolean selfChange) {
            refreshDayNightToggle();
        }
    };

    /**
     * Statuts affichés à la place de l'icône météo.
     */
    enum WeatherStatus {
        SEARCHING("Recherche position…", R.drawable.ic_status_searching, R.color.ui_text_secondary),
        OFFLINE("Attente de connexion…", R.drawable.ic_status_offline, R.color.ui_text_secondary),
        NO_GPS("Permission GPS manquante", R.drawable.ic_status_no_gps, R.color.ui_warning);

        final String text;
        final int icon;
        final int color;

        WeatherStatus(String text, int icon, int color) {
            this.text = text;
            this.icon = icon;
            this.color = color;
        }
    }

    /**
     * Client du service de géolocalisation de Google Play Services.
     */
    private final FusedLocationProviderClient fusedLocationClient;

    /**
     * Callback déclenché à chaque nouvelle mise à jour de la position GPS.
     */
    private LocationCallback locationCallback;

    /**
     * Dernière position géographique obtenue ou récupérée depuis le cache.
     */
    private Location lastKnownLocation = null;

    /**
     * Gestionnaire système vérifiant l'état de la connexion Internet de l'appareil.
     */
    private ConnectivityManager connectivityManager;

    /**
     * Callback déclenché par le système lorsque la connexion Internet devient disponible.
     */
    private ConnectivityManager.NetworkCallback networkCallback;

    /**
     * Indicateur précisant si le composant est actuellement en mode attente du retour du réseau.
     */
    private boolean isWaitingForNetwork = false;

    /**
     * Gestionnaire attaché au thread principal (UI) exécutant la boucle de rafraîchissement météo.
     */
    private final Handler weatherHandler = new Handler(Looper.getMainLooper());

    /**
     * Client HTTP asynchrone utilisé pour interroger l'API météorologique.
     */
    private final OkHttpClient httpClient = new OkHttpClient();

    /**
     * Service d'exécution asynchrone mono-thread dédié aux opérations lourdes (ex: Geocoder).
     */
    private final ExecutorService executorService = Executors.newSingleThreadExecutor();

    /**
     * Référence vers le service de télémétrie de la voiture.
     */
    private TelemetryService telemetryService;

    /**
     * Indicateur d'état précisant si la vue est actuellement connectée (bind) au service de télémétrie.
     */
    private boolean isBound = false;

    /**
     * Instance stable de l'observateur, conservée pour pouvoir se désabonner via
     * {@link com.rguilbeau.carlauncher.service.telemetry.canbus.data.Property#unbind}.
     */
    private final Consumer<Integer> outsideTemperatureObserver = this::onOutsideTemperatureChanged;

    /**
     * Gestionnaire de connexion entre la vue et le service de télémétrie.
     */
    private final ServiceConnection serviceConnection = new ServiceConnection() {
        /**
         * Récupère l'instance du service de télémétrie et s'abonne à la température extérieure.
         */
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            TelemetryService.LocalBinder binder = (TelemetryService.LocalBinder) service;
            telemetryService = binder.getService();
            telemetryService.getData().outsideTemperature.bind(outsideTemperatureObserver);
            isBound = true;
            CarLog.d(TAG, "Connected to TelemetryService");
        }

        /**
         * Oublie la référence au service de télémétrie devenue invalide.
         */
        @Override
        public void onServiceDisconnected(ComponentName name) {
            isBound = false;
            telemetryService = null;
            CarLog.d(TAG, "Disconnected from TelemetryService");
        }
    };

    /**
     * Énumération des conditions météorologiques majeures gérées par l'interface.
     */
    enum WeatherType { SUN, SUN_CLOUD, CLOUD, RAIN, SNOW, THUNDERSTORM }

    /**
     * Énumération de la période de la journée pour adapter le thème visuel (jour/nuit).
     */
    enum WeatherTime { DAY, NIGHT }

    /**
     * Dictionnaire mappant le moment de la journée et la condition météo à leur icône (R.drawable).
     */
    private final Map<WeatherTime, Map<WeatherType, Integer>> weatherIconMap;

    /**
     * Constructeur utilisé lors de l'instanciation de la vue depuis un fichier XML.
     * Initialise les vues, le dictionnaire visuel et les gestionnaires de services.
     *
     * @param context Le contexte de l'application ou de l'activité.
     * @param attrs   Les attributs XML définis pour cette vue.
     */
    public CardWeather(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);

        weatherIconMap = Map.of(
                WeatherTime.DAY, Map.of(
                        WeatherType.SUN, R.drawable.ic_wx_sun,
                        WeatherType.SUN_CLOUD, R.drawable.ic_wx_sun_cloud,
                        WeatherType.CLOUD, R.drawable.ic_wx_cloud,
                        WeatherType.RAIN, R.drawable.ic_wx_rain,
                        WeatherType.SNOW, R.drawable.ic_wx_snow,
                        WeatherType.THUNDERSTORM, R.drawable.ic_wx_storm
                ),
                WeatherTime.NIGHT, Map.of(
                        WeatherType.SUN, R.drawable.ic_wx_moon,
                        WeatherType.SUN_CLOUD, R.drawable.ic_wx_moon_cloud,
                        WeatherType.CLOUD, R.drawable.ic_wx_cloud,
                        WeatherType.RAIN, R.drawable.ic_wx_rain,
                        WeatherType.SNOW, R.drawable.ic_wx_snow,
                        WeatherType.THUNDERSTORM, R.drawable.ic_wx_storm
                )
        );

        LayoutInflater.from(context).inflate(R.layout.card_weather, this, true);

        txtWeatherTemp = findViewById(R.id.txtWeatherTemp);
        imageViewWeatherIcon = findViewById(R.id.imageViewWeatherIcon);
        layoutWeatherStatus = findViewById(R.id.layoutWeatherStatus);
        imgWeatherStatus = findViewById(R.id.imgWeatherStatus);
        txtWeatherStatus = findViewById(R.id.txtWeatherStatus);
        btnDay = findViewById(R.id.btnDay);
        btnNight = findViewById(R.id.btnNight);

        txtClock = findViewById(R.id.txtClock);
        fitClockToDigits();

        toggleDayNight = findViewById(R.id.toggleDayNight);
        toggleDayNightThumb = findViewById(R.id.toggleDayNightThumb);
        toggleDayNight.setOnClickListener(v -> {
            DayNightStrategy.apply(getContext(), !DayNightStrategy.isDay(getContext()));
            refreshDayNightToggle();
        });

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(context);
        connectivityManager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
    }

    /**
     * Mode compact de l'accueil en guidage (docs/maquette/ClockCard.dc.html, option compact) :
     * marges resserrées et heure en 72 au lieu de 76. La hauteur de la carte (148 au lieu de 184)
     * est donnée par l'accueil.
     */
    public void setCompact(boolean compact) {
        float density = getResources().getDisplayMetrics().density;
        View root = findViewById(R.id.card_root);
        root.setPadding(root.getPaddingLeft(), Math.round((compact ? 16 : 18) * density),
                root.getPaddingRight(), Math.round((compact ? 16 : 32) * density));
        txtClock.setTextSize(TypedValue.COMPLEX_UNIT_PX, getResources().getDimension(
                compact ? R.dimen.ui_text_clock_compact : R.dimen.ui_text_clock));
        fitClockToDigits();
    }

    /**
     * Ramène la boîte de l'heure à ses chiffres, avec la même marge dessus et dessous : centrée
     * verticalement sur le sélecteur Jour/Nuit, ce sont les chiffres qui sont centrés, pas
     * l'interligne de la police (qui dépasserait aussi de la carte).
     * Marges intérieures négatives : TextViewCompat.setFirstBaselineToTopHeight refuse de
     * descendre sous l'interligne de la police.
     */
    private void fitClockToDigits() {
        float size = txtClock.getTextSize();
        int margin = Math.round(CLOCK_DIGIT_MARGIN_DP * getResources().getDisplayMetrics().density);
        Paint.FontMetricsInt metrics = txtClock.getPaint().getFontMetricsInt();
        txtClock.setPadding(txtClock.getPaddingLeft(),
                Math.round(size * DIGIT_TOP_EM) + margin + metrics.ascent,
                txtClock.getPaddingRight(),
                Math.round(size * DIGIT_BOTTOM_EM) + margin - metrics.descent);
    }

    /**
     * Méthode du cycle de vie appelée lorsque la vue est attachée à l'écran.
     * Charge le cache, s'abonne au GPS et déclenche la première tentative de mise à jour.
     */
    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();

        // Se connecte au service de télémétrie pour la température extérieure du véhicule
        try {
            Intent intent = new Intent(getContext(), TelemetryService.class);
            getContext().bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE);
        } catch (Exception e) {
            CarLog.e(TAG, "Error binding to TelemetryService", e);
        }

        // Suit la luminosité système pour le sélecteur Jour/Nuit
        getContext().getContentResolver().registerContentObserver(
                Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS), false, brightnessObserver);
        refreshDayNightToggle();

        // Charge la position depuis les SharedPreferences
        loadLocationFromPrefs();

        // S'abonne au GPS pour garder la position à jour au fil du trajet
        subscribeToLocationUpdates();

        // Lance le premier cycle (utilisera instantanément la position chargée si elle existe)
        if (weatherHandler != null) {
            weatherHandler.post(this);
        }
    }

    /**
     * Restaure la dernière position géographique enregistrée dans les SharedPreferences.
     * Permet d'éviter l'attente du signal GPS lors d'un démarrage à froid.
     */
    private void loadLocationFromPrefs() {
        SharedPreferences prefs = getContext().getSharedPreferences(PerfsKey.getPrefsName(), Context.MODE_PRIVATE);
        if (prefs.contains(PerfsKey.CardWeather.getLastLat()) && prefs.contains(PerfsKey.CardWeather.getLastLon())) {
            float lat = prefs.getFloat(PerfsKey.CardWeather.getLastLat(), 0f);
            float lon = prefs.getFloat(PerfsKey.CardWeather.getLastLon(), 0f);

            lastKnownLocation = new Location("CacheManuel");
            lastKnownLocation.setLatitude(lat);
            lastKnownLocation.setLongitude(lon);

            CarLog.i(TAG, "Location loaded from SharedPreferences.");
        }
    }

    /**
     * Sauvegarde de manière persistante la position GPS actuelle dans les SharedPreferences.
     *
     * @param location L'objet Location contenant les coordonnées à sauvegarder.
     */
    private void saveLocationToPrefs(Location location) {
        if (location == null) return;
        SharedPreferences prefs = getContext().getSharedPreferences(PerfsKey.getPrefsName(), Context.MODE_PRIVATE);
        prefs.edit()
                .putFloat(PerfsKey.CardWeather.getLastLat(), (float) location.getLatitude())
                .putFloat(PerfsKey.CardWeather.getLastLon(), (float) location.getLongitude())
                .apply();
    }

    /**
     * S'abonne au fournisseur de position (FusedLocationProvider) pour recevoir des mises à jour périodiques.
     * Déclenche une actualisation immédiate de la météo si aucune position n'était précédemment connue.
     */
    @SuppressLint("MissingPermission")
    private void subscribeToLocationUpdates() {
        if (!PermissionManager.hasLocationPermission(getContext())) {
            CarLog.w(TAG, "Location permission missing for weather.");
            showStatus(WeatherStatus.NO_GPS);
            return;
        }

        // Demande une mise à jour équilibrée (toutes les 5 mins environ)
        LocationRequest locationRequest = new LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 300000).build();

        locationCallback = new LocationCallback() {
            /**
             * Met à jour et sauvegarde la position reçue, et force un rafraîchissement immédiat
             * si aucune position n'était connue jusqu'ici.
             */
            @Override
            public void onLocationResult(@NonNull LocationResult locationResult) {
                boolean wasNull = (lastKnownLocation == null);
                lastKnownLocation = locationResult.getLastLocation();

                // Sauvegarde la nouvelle position fraîche
                saveLocationToPrefs(lastKnownLocation);

                // Si on n'avait vraiment AUCUNE position (même pas dans les SharedPreferences),
                // on force un rafraîchissement météo immédiat dès le premier fix.
                if (wasNull && lastKnownLocation != null) {
                    CarLog.i(TAG, "First GPS fix obtained. Launching weather update immediately.");
                    weatherHandler.removeCallbacks(CardWeather.this);
                    weatherHandler.post(CardWeather.this);
                }
            }
        };

        fusedLocationClient.requestLocationUpdates(locationRequest, locationCallback, Looper.getMainLooper());
    }

    /**
     * Implémentation de l'interface Runnable. Invoque la logique de mise à jour météorologique.
     */
    @Override
    public void run() {
        executeWeatherUpdate();
    }

    /**
     * Évalue les conditions (GPS et Réseau) et lance la récupération des données météorologiques.
     * Affiche les états d'attente sur l'interface si un prérequis manque.
     */
    private void executeWeatherUpdate() {
        if (lastKnownLocation == null) {
            CarLog.w(TAG, "Waiting for GPS fix...");
            showStatus(WeatherStatus.SEARCHING);
            scheduleNextUpdate();
            return;
        }

        if (hasInternetConnection()) {
            fetchCityName(lastKnownLocation.getLatitude(), lastKnownLocation.getLongitude());
            fetchWeather(lastKnownLocation.getLatitude(), lastKnownLocation.getLongitude());
        } else {
            waitForInternetAndFetch();
        }
    }

    /**
     * Planifie la prochaine exécution de la mise à jour météo sur le thread principal.
     */
    private void scheduleNextUpdate() {
        if (weatherHandler != null) {
            weatherHandler.removeCallbacks(this);
            weatherHandler.postDelayed(this, REFRESH_INTERVAL_MS);
        }
    }

    /**
     * Vérifie de manière synchrone si l'appareil dispose d'une connexion Internet active.
     *
     * @return true si une connexion Internet est établie, false sinon.
     */
    private boolean hasInternetConnection() {
        if (connectivityManager == null) return false;
        Network activeNetwork = connectivityManager.getActiveNetwork();
        NetworkCapabilities caps = connectivityManager.getNetworkCapabilities(activeNetwork);
        return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }

    /**
     * S'abonne aux événements de connectivité du système.
     * Déclenche une nouvelle tentative de mise à jour dès qu'Internet est de nouveau disponible.
     */
    private void waitForInternetAndFetch() {
        if (isWaitingForNetwork || connectivityManager == null) return;

        isWaitingForNetwork = true;
        CarLog.i(TAG, "No Internet connection. Subscribing to network availability events...");
        showStatus(WeatherStatus.OFFLINE);

        NetworkRequest request = new NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build();

        networkCallback = new ConnectivityManager.NetworkCallback() {
            /**
             * Se désabonne du callback réseau et relance la mise à jour météo dès que la connexion revient.
             */
            @Override
            public void onAvailable(@NonNull Network network) {
                super.onAvailable(network);
                isWaitingForNetwork = false;
                connectivityManager.unregisterNetworkCallback(this);

                CarLog.i(TAG, "Internet connection restored! Relaunching weather fetch.");
                weatherHandler.post(() -> executeWeatherUpdate());
            }
        };

        connectivityManager.registerNetworkCallback(request, networkCallback);
    }

    /**
     * Effectue une requête asynchrone au Geocoder pour obtenir le nom de la ville
     * correspondant aux coordonnées fournies, et l'inscrit dans les journaux (logs).
     *
     * @param lat La latitude.
     * @param lon La longitude.
     */
    private void fetchCityName(double lat, double lon) {
        executorService.execute(() -> {
            try {
                Geocoder geocoder = new Geocoder(getContext(), Locale.getDefault());
                List<Address> addresses = geocoder.getFromLocation(lat, lon, 1);

                if (addresses != null && !addresses.isEmpty()) {
                    Address address = addresses.get(0);
                    String cityName = address.getLocality() != null ? address.getLocality() : address.getSubAdminArea();

                    if (cityName != null) {
                        CarLog.i(TAG, "City found: " + cityName);
                    }
                }
            } catch (Exception e) {
                CarLog.e(TAG, "Error retrieving city name via Geocoder", e);
            }
        });
    }

    /**
     * Envoie une requête HTTP à l'API Open-Meteo pour obtenir les conditions actuelles.
     * Parse la réponse JSON et met à jour l'interface utilisateur.
     *
     * @param lat La latitude géographique.
     * @param lon La longitude géographique.
     */
    private void fetchWeather(double lat, double lon) {
        String url = "https://api.open-meteo.com/v1/forecast?latitude=" + lat + "&longitude=" + lon + "&current_weather=true&daily=sunrise,sunset&timezone=auto";
        Request request = new Request.Builder().url(url).build();

        httpClient.newCall(request).enqueue(new Callback() {
            /**
             * Journalise l'échec réseau et replanifie une nouvelle tentative.
             */
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                CarLog.e(TAG, "Failed to execute Open-Meteo API request", e);
                scheduleNextUpdate();
            }

            /**
             * Parse la réponse JSON de l'API et met à jour l'affichage météo, ou replanifie en cas d'échec.
             */
            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) {
                if (response.isSuccessful() && response.body() != null) {
                    try {
                        String jsonData = response.body().string();
                        JSONObject jsonObject = new JSONObject(jsonData);
                        JSONObject currentWeather = jsonObject.getJSONObject("current_weather");
                        JSONObject daily = jsonObject.getJSONObject("daily");

                        int weatherCode = currentWeather.getInt("weathercode");
                        String currentTimeStr = currentWeather.getString("time");

                        String sunriseStr = daily.getJSONArray("sunrise").getString(0);
                        String sunsetStr = daily.getJSONArray("sunset").getString(0);

                        WeatherType type = mapWeatherCodeToType(weatherCode);
                        WeatherTime time = determineWeatherTime(currentTimeStr, sunriseStr, sunsetStr);
                        int icon = getWeatherIcon(time, type);

                        post(() -> showWeatherIcon(icon));

                        scheduleNextUpdate();

                    } catch (Exception e) {
                        CarLog.e(TAG, "Error parsing weather JSON response", e);
                        scheduleNextUpdate();
                    }
                } else {
                    CarLog.e(TAG, "Server error during weather request. Code: " + response.code());
                    scheduleNextUpdate();
                }
            }
        });
    }

    /**
     * Reçoit la nouvelle température extérieure du véhicule et met à jour l'affichage sur le
     * thread principal (voir la doc de
     * {@link com.rguilbeau.carlauncher.service.telemetry.canbus.data.Property} pour le thread
     * d'appel de cet observateur).
     *
     * @param temperature La température extérieure en °C.
     */
    private void onOutsideTemperatureChanged(Integer temperature) {
        post(() -> {
            if (txtWeatherTemp != null) {
                txtWeatherTemp.setText(temperature + "°C");
            }
        });
    }

    /**
     * Calcule si l'heure actuelle correspond au jour ou à la nuit en fonction des heures
     * de lever et de coucher du soleil fournies par l'API.
     *
     * @param current L'horodatage actuel.
     * @param sunrise L'horodatage du lever du soleil.
     * @param sunset  L'horodatage du coucher du soleil.
     * @return WeatherTime.DAY si le soleil est levé, sinon WeatherTime.NIGHT.
     */
    private WeatherTime determineWeatherTime(String current, String sunrise, String sunset) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                LocalDateTime currTime = LocalDateTime.parse(current);
                LocalDateTime sunrTime = LocalDateTime.parse(sunrise);
                LocalDateTime sunsTime = LocalDateTime.parse(sunset);

                if (currTime.isAfter(sunrTime) && currTime.isBefore(sunsTime)) {
                    return WeatherTime.DAY;
                } else {
                    return WeatherTime.NIGHT;
                }
            } else {
                if (current.compareTo(sunrise) >= 0 && current.compareTo(sunset) < 0) {
                    return WeatherTime.DAY;
                }
                return WeatherTime.NIGHT;
            }
        } catch (Exception e) {
            CarLog.e(TAG, "Error parsing sunrise/sunset times", e);
            return WeatherTime.DAY;
        }
    }

    /**
     * Mappe le code météorologique WMO (World Meteorological Organization)
     * renvoyé par l'API vers l'énumération interne.
     *
     * @param weatherCode Le code météorologique entier (0 à 99).
     * @return Le WeatherType correspondant.
     */
    private WeatherType mapWeatherCodeToType(int weatherCode) {
        if (weatherCode == 0) return WeatherType.SUN;
        if (weatherCode >= 1 && weatherCode <= 2) return WeatherType.SUN_CLOUD;
        if (weatherCode == 3) return WeatherType.CLOUD;
        if (weatherCode >= 51 && weatherCode <= 67) return WeatherType.RAIN;
        if (weatherCode >= 71 && weatherCode <= 77) return WeatherType.SNOW;
        if (weatherCode >= 95) return WeatherType.THUNDERSTORM;

        return WeatherType.CLOUD;
    }

    /**
     * Récupère l'icône adaptée aux conditions.
     *
     * @param time La période de la journée (Jour/Nuit).
     * @param type Les conditions météorologiques.
     * @return La référence R.drawable de l'icône.
     */
    private int getWeatherIcon(WeatherTime time, WeatherType type) {
        Map<WeatherType, Integer> iconMap = weatherIconMap.getOrDefault(time, weatherIconMap.get(WeatherTime.DAY));
        return iconMap.getOrDefault(type, iconMap.get(WeatherType.SUN));
    }

    /**
     * Affiche l'icône météo et masque le statut. À appeler sur le thread principal.
     *
     * @param icon La référence R.drawable de l'icône.
     */
    private void showWeatherIcon(int icon) {
        imageViewWeatherIcon.setImageResource(icon);
        imageViewWeatherIcon.setVisibility(View.VISIBLE);
        layoutWeatherStatus.setVisibility(View.GONE);
    }

    /**
     * Affiche un statut à la place de l'icône météo (peut être appelée depuis n'importe quel thread).
     *
     * @param status Le statut à afficher.
     */
    private void showStatus(WeatherStatus status) {
        post(() -> {
            int color = ContextCompat.getColor(getContext(), status.color);
            imgWeatherStatus.setImageResource(status.icon);
            imgWeatherStatus.setImageTintList(ColorStateList.valueOf(color));
            txtWeatherStatus.setText(status.text);
            txtWeatherStatus.setTextColor(color);
            layoutWeatherStatus.setVisibility(View.VISIBLE);
            imageViewWeatherIcon.setVisibility(View.GONE);
        });
    }

    /**
     * Place la pastille de l'interrupteur sous le soleil ou la lune selon la luminosité système
     * courante (glissement animé quand le mode change).
     */
    private void refreshDayNightToggle() {
        boolean day = DayNightStrategy.isDay(getContext());
        int selectedColor = ContextCompat.getColor(getContext(), R.color.ui_sun);
        int idleColor = ContextCompat.getColor(getContext(), R.color.ui_text_secondary);

        btnDay.setImageTintList(ColorStateList.valueOf(day ? selectedColor : idleColor));
        btnNight.setImageTintList(ColorStateList.valueOf(day ? idleColor : selectedColor));
        toggleDayNight.setContentDescription(day
                ? "Luminosité Jour. Appuyer pour passer en Nuit"
                : "Luminosité Nuit. Appuyer pour passer en Jour");

        // Décalage de la lune : sa largeur plus la marge entre les deux icônes.
        float target = day ? 0f : btnNight.getLeft();
        if (shownDay == null || btnNight.getLeft() == 0) {
            toggleDayNightThumb.animate().cancel();
            toggleDayNightThumb.setTranslationX(target);
        } else if (shownDay != day) {
            toggleDayNightThumb.animate().translationX(target).setDuration(220)
                    .setInterpolator(new DecelerateInterpolator()).start();
        }
        shownDay = btnNight.getLeft() == 0 ? null : day;
    }

    /**
     * Agrandit la zone d'appui de l'interrupteur de luminosité tout autour (dans la carte).
     */
    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (toggleDayNight == null || toggleDayNight.getWidth() == 0) return;
        toggleDayNight.getDrawingRect(toggleTouchRect);
        offsetDescendantRectToMyCoords(toggleDayNight, toggleTouchRect);
        int slop = Math.round(TOGGLE_TOUCH_SLOP_DP * getResources().getDisplayMetrics().density);
        toggleTouchRect.inset(-slop, -slop);
        toggleTouchRect.intersect(0, 0, getWidth(), getHeight());
        setTouchDelegate(new TouchDelegate(toggleTouchRect, toggleDayNight));
        if (shownDay == null) refreshDayNightToggle();
    }

    /**
     * Méthode du cycle de vie appelée lorsque la vue est détachée de la fenêtre (destruction).
     * Libère les ressources, annule les tâches planifiées et se désabonne des listeners
     * pour prévenir les fuites de mémoire.
     */
    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();

        getContext().getContentResolver().unregisterContentObserver(brightnessObserver);

        if (weatherHandler != null) {
            weatherHandler.removeCallbacks(this);
        }
        if (fusedLocationClient != null && locationCallback != null) {
            fusedLocationClient.removeLocationUpdates(locationCallback);
        }
        if (connectivityManager != null && networkCallback != null && isWaitingForNetwork) {
            try {
                connectivityManager.unregisterNetworkCallback(networkCallback);
            } catch (Exception ignored) { }
            isWaitingForNetwork = false;
        }

        if (isInEditMode()) return;

        try {
            if (isBound) {
                if (telemetryService != null) {
                    telemetryService.getData().outsideTemperature.unbind(outsideTemperatureObserver);
                }
                getContext().unbindService(serviceConnection);
                isBound = false;
            }
        } catch (Exception e) {
            CarLog.e(TAG, "Error disconnecting telemetry service", e);
        }
    }
}