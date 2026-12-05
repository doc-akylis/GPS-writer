package com.zcshou.gogogo;

import android.Manifest;
import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.ActionBarDrawerToggle;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.Toolbar;
import androidx.cardview.widget.CardView;
import androidx.core.app.ActivityCompat;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.preference.PreferenceManager;

import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.navigation.NavigationView;
import com.zcshou.database.DataBaseFavorites;
import com.zcshou.service.ServiceGo;

import org.json.JSONArray;
import org.json.JSONObject;
import org.osmdroid.api.IMapController;
import org.osmdroid.config.Configuration;
import org.osmdroid.events.MapEventsReceiver;
import org.osmdroid.tileprovider.tilesource.TileSourceFactory;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.MapEventsOverlay;
import org.osmdroid.views.overlay.Marker;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public class MainActivity extends BaseActivity implements NavigationView.OnNavigationItemSelectedListener {

    public static final String LAT_MSG_ID = "LAT_VALUE";
    public static final String LNG_MSG_ID = "LNG_VALUE";
    public static final String ALT_MSG_ID = "ALT_VALUE";

    private static MainActivity sInstance;

    // Ponto padrão inicial: São Paulo, Brasil (-23.55052, -46.63331)
    private GeoPoint mCurrentPoint = new GeoPoint(-23.550520, -46.633308);
    private String mCurrentPlaceName = "São Paulo, SP";

    // Componentes do OSMDroid
    private MapView mMapView;
    private IMapController mMapController;
    private Marker mPinMarker;

    // Componentes de Busca
    private EditText mEtSearch;
    private ImageButton mBtnSearch;
    private CardView mCardSearchResults;
    private ListView mLvSearchResults;
    private final List<SearchResultItem> mSearchResults = new ArrayList<>();
    private ArrayAdapter<String> mSearchAdapter;
    private final OkHttpClient mHttpClient = new OkHttpClient();

    // Controles no Rodapé
    private TextView mTvPlaceName;
    private TextView mTvCoordinates;
    private Button mBtnStartStopMock;
    private ImageButton mBtnFavCurrent;
    private ImageButton mBtnViewFavorites;

    // Banco de Dados
    private DataBaseFavorites mDbFavorites;
    private SharedPreferences mPrefs;
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());

    private static class SearchResultItem {
        String displayName;
        double lat;
        double lon;

        SearchResultItem(String displayName, double lat, double lon) {
            this.displayName = displayName;
            this.lat = lat;
            this.lon = lon;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        sInstance = this;

        // Inicializar configurações do OSMDroid de forma segura no armazenamento interno
        try {
            java.io.File basePath = new java.io.File(getFilesDir(), "osmdroid");
            Configuration.getInstance().setOsmdroidBasePath(basePath);
            java.io.File tileCache = new java.io.File(getCacheDir(), "osmdroid_tiles");
            Configuration.getInstance().setOsmdroidTileCache(tileCache);
            Configuration.getInstance().load(this, PreferenceManager.getDefaultSharedPreferences(this));
            Configuration.getInstance().setUserAgentValue(getPackageName());
        } catch (Exception e) {
            e.printStackTrace();
        }

        setContentView(R.layout.activity_main);

        mPrefs = PreferenceManager.getDefaultSharedPreferences(this);
        mDbFavorites = new DataBaseFavorites(this);

        initToolbarAndDrawer();
        initViews();
        initMap();
        checkAndRequestPermissions();
    }

    private void initToolbarAndDrawer() {
        Toolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setTitle(getString(R.string.app_name));
        setSupportActionBar(toolbar);

        DrawerLayout drawer = findViewById(R.id.drawer_layout);
        ActionBarDrawerToggle toggle = new ActionBarDrawerToggle(
                this, drawer, toolbar,
                R.string.app_name, R.string.app_name
        );
        drawer.addDrawerListener(toggle);
        toggle.syncState();

        NavigationView navigationView = findViewById(R.id.nav_view);
        navigationView.setNavigationItemSelectedListener(this);
    }

    private void initViews() {
        mMapView = findViewById(R.id.osmMapView);

        mEtSearch = findViewById(R.id.et_search_location);
        mBtnSearch = findViewById(R.id.btn_search_go);
        mCardSearchResults = findViewById(R.id.card_search_results);
        mLvSearchResults = findViewById(R.id.lv_search_results);

        mTvPlaceName = findViewById(R.id.tv_place_name);
        mTvCoordinates = findViewById(R.id.tv_coordinates);
        mBtnStartStopMock = findViewById(R.id.btn_start_stop_mock);
        mBtnFavCurrent = findViewById(R.id.btn_fav_current);
        mBtnViewFavorites = findViewById(R.id.btn_view_favorites);

        // Botões de Zoom e Centralizar
        FloatingActionButton fabMyLoc = findViewById(R.id.fab_my_location);
        FloatingActionButton fabZoomIn = findViewById(R.id.fab_zoom_in);
        FloatingActionButton fabZoomOut = findViewById(R.id.fab_zoom_out);

        fabZoomIn.setOnClickListener(v -> {
            if (mMapController != null) mMapController.zoomIn();
        });
        fabZoomOut.setOnClickListener(v -> {
            if (mMapController != null) mMapController.zoomOut();
        });
        fabMyLoc.setOnClickListener(v -> {
            if (mMapController != null && mCurrentPoint != null) {
                mMapController.animateTo(mCurrentPoint);
            }
        });

        // Configuração da Busca
        mSearchAdapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, new ArrayList<>());
        mLvSearchResults.setAdapter(mSearchAdapter);

        mBtnSearch.setOnClickListener(v -> executeSearch(mEtSearch.getText().toString().trim()));
        mEtSearch.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                executeSearch(mEtSearch.getText().toString().trim());
                return true;
            }
            return false;
        });

        mLvSearchResults.setOnItemClickListener((parent, view, position, id) -> {
            if (position < mSearchResults.size()) {
                SearchResultItem item = mSearchResults.get(position);
                GeoPoint pt = new GeoPoint(item.lat, item.lon);
                updateSelectedPosition(pt, item.displayName);
                mCardSearchResults.setVisibility(View.GONE);
                mMapController.animateTo(pt);
            }
        });

        // Botão Iniciar / Parar Fake GPS
        mBtnStartStopMock.setOnClickListener(v -> toggleFakeGps());

        // Botão Favoritar Este Ponto
        mBtnFavCurrent.setOnClickListener(v -> showAddFavoriteDialog());

        // Botão Ver Lista de Favoritos
        mBtnViewFavorites.setOnClickListener(v -> showFavoritesDialog());
    }

    private void initMap() {
        mMapView.setTileSource(TileSourceFactory.MAPNIK);
        mMapView.setMultiTouchControls(true);

        mMapController = mMapView.getController();
        mMapController.setZoom(16.0);

        // Restaurar última posição salva, se houver
        double savedLat = Double.longBitsToDouble(mPrefs.getLong("last_lat", Double.doubleToLongBits(mCurrentPoint.getLatitude())));
        double savedLng = Double.longBitsToDouble(mPrefs.getLong("last_lng", Double.doubleToLongBits(mCurrentPoint.getLongitude())));
        mCurrentPoint = new GeoPoint(savedLat, savedLng);

        mMapController.setCenter(mCurrentPoint);

        // Marcador no mapa
        mPinMarker = new Marker(mMapView);
        mPinMarker.setPosition(mCurrentPoint);
        mPinMarker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM);
        mPinMarker.setTitle(mCurrentPlaceName);
        mPinMarker.setDraggable(true);
        mPinMarker.setOnMarkerDragListener(new Marker.OnMarkerDragListener() {
            @Override
            public void onMarkerDrag(Marker marker) {}

            @Override
            public void onMarkerDragEnd(Marker marker) {
                updateSelectedPosition(marker.getPosition(), null);
            }

            @Override
            public void onMarkerDragStart(Marker marker) {}
        });
        mMapView.getOverlays().add(mPinMarker);

        // Toque no mapa para posicionar marcador
        MapEventsOverlay mapEventsOverlay = new MapEventsOverlay(new MapEventsReceiver() {
            @Override
            public boolean singleTapConfirmedHelper(GeoPoint p) {
                mCardSearchResults.setVisibility(View.GONE);
                updateSelectedPosition(p, null);
                return true;
            }

            @Override
            public boolean longPressHelper(GeoPoint p) {
                mCardSearchResults.setVisibility(View.GONE);
                updateSelectedPosition(p, null);
                return true;
            }
        });
        mMapView.getOverlays().add(0, mapEventsOverlay);

        updateCoordsUI();
    }

    private void updateSelectedPosition(GeoPoint point, String placeName) {
        this.mCurrentPoint = point;
        if (mPinMarker != null) {
            mPinMarker.setPosition(point);
            mMapView.invalidate();
        }

        if (placeName != null && !placeName.isEmpty()) {
            this.mCurrentPlaceName = placeName;
        } else {
            this.mCurrentPlaceName = String.format(Locale.getDefault(), "Lat: %.5f, Lng: %.5f", point.getLatitude(), point.getLongitude());
        }

        // Salvar última posição
        mPrefs.edit()
                .putLong("last_lat", Double.doubleToRawLongBits(point.getLatitude()))
                .putLong("last_lng", Double.doubleToRawLongBits(point.getLongitude()))
                .apply();

        updateCoordsUI();
    }

    private void updateCoordsUI() {
        mTvPlaceName.setText(mCurrentPlaceName);
        mTvCoordinates.setText(String.format(Locale.getDefault(), "Lat: %.5f | Lng: %.5f",
                mCurrentPoint.getLatitude(), mCurrentPoint.getLongitude()));
    }

    private void executeSearch(String query) {
        if (query.isEmpty()) return;

        // Verificar se é entrada direta de coordenadas (ex: -23.55, -46.63)
        if (query.contains(",")) {
            String[] parts = query.split(",");
            if (parts.length == 2) {
                try {
                    double lat = Double.parseDouble(parts[0].trim());
                    double lng = Double.parseDouble(parts[1].trim());
                    if (lat >= -90 && lat <= 90 && lng >= -180 && lng <= 180) {
                        GeoPoint directPt = new GeoPoint(lat, lng);
                        updateSelectedPosition(directPt, "Coordenada Manual");
                        mMapController.animateTo(directPt);
                        mCardSearchResults.setVisibility(View.GONE);
                        return;
                    }
                } catch (NumberFormatException ignored) {}
            }
        }

        // Busca Geográfica via OpenStreetMap Nominatim
        try {
            String encodedQuery = URLEncoder.encode(query, StandardCharsets.UTF_8.name());
            String url = "https://nominatim.openstreetmap.org/search?q=" + encodedQuery + "&format=json&limit=5&addressdetails=1";

            Request request = new Request.Builder()
                    .url(url)
                    .header("User-Agent", "FakeGPSPro/1.0 (Android)")
                    .build();

            mHttpClient.newCall(request).enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call call, @NonNull IOException e) {
                    mMainHandler.post(() -> Toast.makeText(MainActivity.this, "Erro ao buscar local", Toast.LENGTH_SHORT).show());
                }

                @Override
                public void onResponse(@NonNull Call call, @NonNull Response response) throws IOException {
                    if (response.isSuccessful() && response.body() != null) {
                        String jsonStr = response.body().string();
                        try {
                            JSONArray array = new JSONArray(jsonStr);
                            mSearchResults.clear();
                            List<String> labels = new ArrayList<>();

                            for (int i = 0; i < array.length(); i++) {
                                JSONObject obj = array.getJSONObject(i);
                                String name = obj.getString("display_name");
                                double lat = obj.getDouble("lat");
                                double lon = obj.getDouble("lon");
                                mSearchResults.add(new SearchResultItem(name, lat, lon));
                                labels.add(name);
                            }

                            mMainHandler.post(() -> {
                                if (mSearchResults.isEmpty()) {
                                    Toast.makeText(MainActivity.this, "Nenhum resultado encontrado", Toast.LENGTH_SHORT).show();
                                    mCardSearchResults.setVisibility(View.GONE);
                                } else {
                                    mSearchAdapter.clear();
                                    mSearchAdapter.addAll(labels);
                                    mSearchAdapter.notifyDataSetChanged();
                                    mCardSearchResults.setVisibility(View.VISIBLE);
                                }
                            });
                        } catch (Exception e) {
                            mMainHandler.post(() -> Toast.makeText(MainActivity.this, "Erro no processamento da busca", Toast.LENGTH_SHORT).show());
                        }
                    }
                }
            });
        } catch (Exception e) {
            Toast.makeText(this, "Erro na URL de busca", Toast.LENGTH_SHORT).show();
        }
    }

    private void toggleFakeGps() {
        if (isServiceRunning(ServiceGo.class)) {
            // Desligar Imediatamente
            ServiceGo.stopMockImmediately(this);
            mBtnStartStopMock.setText("INICIAR FAKE GPS");
            mBtnStartStopMock.setBackgroundColor(Color.parseColor("#00897B"));
            Toast.makeText(this, "Fake GPS desligado!", Toast.LENGTH_SHORT).show();
        } else {
            // Iniciar Fake GPS
            if (!Settings.canDrawOverlays(this)) {
                new AlertDialog.Builder(this)
                        .setTitle("Permissão de Sobreposição Necessária")
                        .setMessage("Para exibir a bolha flutuante e o joystick enquanto você usa outros aplicativos, permita a sobreposição de tela nas configurações.")
                        .setPositiveButton("Habilitar", (dialog, which) -> {
                            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:" + getPackageName()));
                            startActivity(intent);
                        })
                        .setNegativeButton("Cancelar", null)
                        .show();
                return;
            }

            if (!com.zcshou.utils.GoUtils.isAllowMockLocation(this)) {
                com.zcshou.utils.GoUtils.showEnableMockLocationDialog(this);
                return;
            }

            Intent intent = new Intent(this, ServiceGo.class);
            intent.putExtra(LAT_MSG_ID, mCurrentPoint.getLatitude());
            intent.putExtra(LNG_MSG_ID, mCurrentPoint.getLongitude());
            intent.putExtra(ALT_MSG_ID, 55.0D);

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent);
            } else {
                startService(intent);
            }

            mBtnStartStopMock.setText("DESLIGAR FAKE GPS");
            mBtnStartStopMock.setBackgroundColor(Color.parseColor("#D32F2F"));
            Toast.makeText(this, "Fake GPS ativado! A bolha flutuante está na tela.", Toast.LENGTH_LONG).show();
        }
    }

    private void showAddFavoriteDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Salvar nos Favoritos");

        final EditText input = new EditText(this);
        input.setHint("Nome do local (ex: Casa, Trabalho, Farm)");
        input.setText(mCurrentPlaceName.length() > 30 ? mCurrentPlaceName.substring(0, 30) : mCurrentPlaceName);
        input.setSelectAllOnFocus(true);
        builder.setView(input);

        builder.setPositiveButton("Salvar", (dialog, which) -> {
            String name = input.getText().toString().trim();
            if (name.isEmpty()) name = "Ponto Favorito";

            long id = mDbFavorites.addFavorite(name, mCurrentPoint.getLatitude(), mCurrentPoint.getLongitude(), 55.0);
            if (id > 0) {
                Toast.makeText(MainActivity.this, "Favorito salvo com sucesso!", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(MainActivity.this, "Erro ao salvar favorito", Toast.LENGTH_SHORT).show();
            }
        });
        builder.setNegativeButton("Cancelar", null);
        builder.show();
    }

    private void showFavoritesDialog() {
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_favorites, null);
        ListView lv = dialogView.findViewById(R.id.dialog_favs_list);
        TextView tvEmpty = dialogView.findViewById(R.id.dialog_favs_empty);
        Button btnClose = dialogView.findViewById(R.id.dialog_favs_btn_close);

        List<Map<String, Object>> favs = mDbFavorites.getAllFavorites();
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(dialogView)
                .create();

        if (favs.isEmpty()) {
            tvEmpty.setVisibility(View.VISIBLE);
            lv.setVisibility(View.GONE);
        } else {
            tvEmpty.setVisibility(View.GONE);
            lv.setVisibility(View.VISIBLE);

            List<String> items = new ArrayList<>();
            for (Map<String, Object> f : favs) {
                String name = (String) f.get("name");
                double lat = (Double) f.get("latitude");
                double lng = (Double) f.get("longitude");
                items.add(String.format(Locale.getDefault(), "%s\n(%.4f, %.4f)", name, lat, lng));
            }

            ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, items);
            lv.setAdapter(adapter);

            lv.setOnItemClickListener((parent, view, position, id) -> {
                Map<String, Object> f = favs.get(position);
                double lat = (Double) f.get("latitude");
                double lng = (Double) f.get("longitude");
                String name = (String) f.get("name");

                GeoPoint pt = new GeoPoint(lat, lng);
                updateSelectedPosition(pt, name);
                mMapController.animateTo(pt);
                dialog.dismiss();
            });

            // Clique longo para excluir
            lv.setOnItemLongClickListener((parent, view, position, id) -> {
                Map<String, Object> f = favs.get(position);
                long favId = (Long) f.get("id");
                String name = (String) f.get("name");

                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("Excluir Favorito")
                        .setMessage("Deseja remover '" + name + "' dos favoritos?")
                        .setPositiveButton("Excluir", (d, w) -> {
                            mDbFavorites.deleteFavorite(favId);
                            dialog.dismiss();
                            showFavoritesDialog(); // Recarrega
                        })
                        .setNegativeButton("Cancelar", null)
                        .show();
                return true;
            });
        }

        btnClose.setOnClickListener(v -> dialog.dismiss());
        dialog.show();
    }

    private boolean isServiceRunning(Class<?> serviceClass) {
        ActivityManager manager = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        if (manager != null) {
            for (ActivityManager.RunningServiceInfo service : manager.getRunningServices(Integer.MAX_VALUE)) {
                if (serviceClass.getName().equals(service.service.getClassName())) {
                    return true;
                }
            }
        }
        return false;
    }

    private void checkAndRequestPermissions() {
        List<String> permissions = new ArrayList<>();
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            permissions.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            permissions.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        }

        if (!permissions.isEmpty()) {
            ActivityCompat.requestPermissions(this, permissions.toArray(new String[0]), 101);
        }
    }

    @Override
    public boolean onNavigationItemSelected(@NonNull MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.nav_history) {
            showFavoritesDialog();
        } else if (id == R.id.nav_settings) {
            startActivity(new Intent(this, SettingsActivity.class));
        } else if (id == R.id.nav_dev) {
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
            } catch (Exception e) {
                Toast.makeText(this, "Não foi possível abrir as Opções do Desenvolvedor", Toast.LENGTH_SHORT).show();
            }
        }

        DrawerLayout drawer = findViewById(R.id.drawer_layout);
        drawer.closeDrawer(GravityCompat.START);
        return true;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mMapView != null) {
            mMapView.onResume();
        }

        // Atualizar estado do botão
        if (isServiceRunning(ServiceGo.class)) {
            mBtnStartStopMock.setText("DESLIGAR FAKE GPS");
            mBtnStartStopMock.setBackgroundColor(Color.parseColor("#D32F2F"));
        } else {
            mBtnStartStopMock.setText("INICIAR FAKE GPS");
            mBtnStartStopMock.setBackgroundColor(Color.parseColor("#00897B"));
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (mMapView != null) {
            mMapView.onPause();
        }
    }

    @Override
    protected void onDestroy() {
        if (sInstance == this) {
            sInstance = null;
        }
        super.onDestroy();
    }

    public static boolean showLocation(String name, String lon, String lat) {
        if (sInstance != null) {
            try {
                double lngVal = Double.parseDouble(lon);
                double latVal = Double.parseDouble(lat);
                GeoPoint pt = new GeoPoint(latVal, lngVal);
                sInstance.mMainHandler.post(() -> {
                    sInstance.updateSelectedPosition(pt, name);
                    if (sInstance.mMapController != null) {
                        sInstance.mMapController.animateTo(pt);
                    }
                });
                return true;
            } catch (Exception ignored) {}
        }
        return false;
    }
}
