package com.zcshou.joystick;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.PixelFormat;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.TextView;

import com.elvishew.xlog.XLog;
import com.zcshou.database.DataBaseFavorites;
import com.zcshou.gogogo.R;
import com.zcshou.utils.GoUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class FloatingOverlayManager {

    public interface OverlayListener {
        void onMoveInfo(double speed, double disLng, double disLat, double angle);
        void onPositionSelected(double lng, double lat, double alt);
        void onKillRequested();
        void onSpeedChanged(double speed);
    }

    private final Context mContext;
    private final WindowManager mWindowManager;
    private final LayoutInflater mInflater;
    private OverlayListener mListener;

    // Views
    private View mBubbleView;
    private View mToolsView;
    private View mJoystickView;
    private View mFavsView;

    // WindowParams
    private WindowManager.LayoutParams mBubbleParams;
    private WindowManager.LayoutParams mToolsParams;
    private WindowManager.LayoutParams mJoystickParams;
    private WindowManager.LayoutParams mFavsParams;

    // State
    private boolean isBubbleAttached = false;
    private boolean isToolsAttached = false;
    private boolean isJoystickAttached = false;
    private boolean isFavsAttached = false;

    private double mCurrentSpeed = 1.2;
    private double mCurLng = 0.0;
    private double mCurLat = 0.0;
    private double mCurAlt = 55.0;

    // Movimentação analógica do joystick
    private GoUtils.TimeCount mTimer;
    private double mAngle = 0;
    private double mR = 0;
    private static final int TIMER_INTERVAL = 1000; // 1s de intervalo realista

    private final DataBaseFavorites mDbFavorites;

    public FloatingOverlayManager(Context context, OverlayListener listener) {
        this.mContext = context;
        this.mListener = listener;
        this.mWindowManager = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        this.mInflater = LayoutInflater.from(context);
        this.mDbFavorites = new DataBaseFavorites(context);

        initViews();
    }

    private void initViews() {
        initBubble();
        initToolsMenu();
        initJoystick();
        initQuickFavs();
    }

    private WindowManager.LayoutParams createBaseParams(int width, int height) {
        WindowManager.LayoutParams params = new WindowManager.LayoutParams();
        params.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        params.format = PixelFormat.RGBA_8888;
        params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
        params.gravity = Gravity.START | Gravity.TOP;
        params.width = width;
        params.height = height;
        return params;
    }

    @SuppressLint("ClickableViewAccessibility")
    private void initBubble() {
        mBubbleParams = createBaseParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT);
        mBubbleParams.x = 20;
        mBubbleParams.y = 350;

        mBubbleView = mInflater.inflate(R.layout.floating_bubble, null);
        mBubbleView.setOnTouchListener(new View.OnTouchListener() {
            private int initialX, initialY;
            private float initialTouchX, initialTouchY;
            private boolean isDrag = false;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        initialX = mBubbleParams.x;
                        initialY = mBubbleParams.y;
                        initialTouchX = event.getRawX();
                        initialTouchY = event.getRawY();
                        isDrag = false;
                        return true;

                    case MotionEvent.ACTION_MOVE:
                        int dx = (int) (event.getRawX() - initialTouchX);
                        int dy = (int) (event.getRawY() - initialTouchY);
                        if (Math.abs(dx) > 10 || Math.abs(dy) > 10) {
                            isDrag = true;
                            mBubbleParams.x = initialX + dx;
                            mBubbleParams.y = initialY + dy;
                            if (isBubbleAttached) {
                                mWindowManager.updateViewLayout(mBubbleView, mBubbleParams);
                            }
                        }
                        return true;

                    case MotionEvent.ACTION_UP:
                        if (!isDrag) {
                            toggleToolsMenu();
                        }
                        return true;
                }
                return false;
            }
        });
    }

    @SuppressLint("ClickableViewAccessibility")
    private void initToolsMenu() {
        mToolsParams = createBaseParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT);
        mToolsParams.x = 50;
        mToolsParams.y = 250;

        mToolsView = mInflater.inflate(R.layout.floating_tools_menu, null);

        // Arrastar Tools
        mToolsView.setOnTouchListener(new DraggableTouchListener(mToolsParams, mToolsView));

        // Botão Fechar / Recolher
        ImageButton btnMin = mToolsView.findViewById(R.id.btn_minimize);
        btnMin.setOnClickListener(v -> hideToolsMenu());

        // Botão Desligar Fake GPS Imediato (Kill Switch)
        Button btnKill = mToolsView.findViewById(R.id.btn_kill_switch);
        btnKill.setOnClickListener(v -> {
            if (mListener != null) {
                mListener.onKillRequested();
            }
        });

        // Alternar Joystick
        Button btnJoy = mToolsView.findViewById(R.id.btn_toggle_joystick);
        btnJoy.setOnClickListener(v -> {
            if (isJoystickAttached) {
                hideJoystick();
            } else {
                showJoystick();
            }
        });

        // Favoritos Rápidos
        Button btnFavs = mToolsView.findViewById(R.id.btn_quick_favorites);
        btnFavs.setOnClickListener(v -> {
            if (isFavsAttached) {
                hideQuickFavs();
            } else {
                showQuickFavs();
            }
        });

        // Velocidades
        setupSpeedButtons(mToolsView);
    }

    private void setupSpeedButtons(View root) {
        Button btnWalk = root.findViewById(R.id.btn_speed_walk);
        Button btnRun = root.findViewById(R.id.btn_speed_run);
        Button btnBike = root.findViewById(R.id.btn_speed_bike);
        Button btnCar = root.findViewById(R.id.btn_speed_car);

        View.OnClickListener clicker = v -> {
            int id = v.getId();
            if (id == R.id.btn_speed_walk) mCurrentSpeed = 1.2;
            else if (id == R.id.btn_speed_run) mCurrentSpeed = 3.6;
            else if (id == R.id.btn_speed_bike) mCurrentSpeed = 9.0;
            else if (id == R.id.btn_speed_car) mCurrentSpeed = 15.0;

            if (mListener != null) {
                mListener.onSpeedChanged(mCurrentSpeed);
            }
            updateJoystickSpeedLabel();
        };

        btnWalk.setOnClickListener(clicker);
        btnRun.setOnClickListener(clicker);
        btnBike.setOnClickListener(clicker);
        btnCar.setOnClickListener(clicker);
    }

    @SuppressLint("ClickableViewAccessibility")
    private void initJoystick() {
        mJoystickParams = createBaseParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT);
        mJoystickParams.x = 100;
        mJoystickParams.y = 500;

        mJoystickView = mInflater.inflate(R.layout.floating_joystick, null);
        mJoystickView.setOnTouchListener(new DraggableTouchListener(mJoystickParams, mJoystickView));

        ImageButton btnClose = mJoystickView.findViewById(R.id.btn_close_joystick);
        btnClose.setOnClickListener(v -> hideJoystick());

        RockerView rocker = mJoystickView.findViewById(R.id.overlay_rocker);
        rocker.setListener((auto, angle, r) -> {
            mAngle = angle;
            mR = r;
            if (r > 0.05) {
                startMovementTimer();
            } else {
                stopMovementTimer();
            }
        });
    }

    private void startMovementTimer() {
        if (mTimer == null) {
            mTimer = new GoUtils.TimeCount(TIMER_INTERVAL, TIMER_INTERVAL);
            mTimer.setListener(new GoUtils.TimeCount.TimeCountListener() {
                @Override
                public void onTick(long millisUntilFinished) {}

                @Override
                public void onFinish() {
                    if (mR > 0.05 && mListener != null) {
                        double disLng = mCurrentSpeed * (TIMER_INTERVAL / 1000.0) * mR * Math.cos(mAngle * 2 * Math.PI / 360) / 1000.0;
                        double disLat = mCurrentSpeed * (TIMER_INTERVAL / 1000.0) * mR * Math.sin(mAngle * 2 * Math.PI / 360) / 1000.0;
                        mListener.onMoveInfo(mCurrentSpeed, disLng, disLat, 90.0F - mAngle);
                        mTimer.start();
                    }
                }
            });
            mTimer.start();
        }
    }

    private void stopMovementTimer() {
        if (mTimer != null) {
            mTimer.cancel();
            mTimer = null;
        }
    }

    private void initQuickFavs() {
        mFavsParams = createBaseParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT);
        mFavsParams.x = 80;
        mFavsParams.y = 200;

        mFavsView = mInflater.inflate(R.layout.floating_quick_favs, null);
        mFavsView.setOnTouchListener(new DraggableTouchListener(mFavsParams, mFavsView));

        ImageButton btnClose = mFavsView.findViewById(R.id.btn_close_favs);
        btnClose.setOnClickListener(v -> hideQuickFavs());
    }

    private void loadFavoritesIntoList() {
        ListView listView = mFavsView.findViewById(R.id.list_quick_favs);
        TextView txtEmpty = mFavsView.findViewById(R.id.txt_no_favs);

        List<Map<String, Object>> favs = mDbFavorites.getAllFavorites();
        if (favs.isEmpty()) {
            txtEmpty.setVisibility(View.VISIBLE);
            listView.setVisibility(View.GONE);
        } else {
            txtEmpty.setVisibility(View.GONE);
            listView.setVisibility(View.VISIBLE);

            List<String> displayList = new ArrayList<>();
            for (Map<String, Object> f : favs) {
                String name = (String) f.get("name");
                double lat = (Double) f.get("latitude");
                double lng = (Double) f.get("longitude");
                displayList.add(String.format(Locale.getDefault(), "%s\n(%.4f, %.4f)", name, lat, lng));
            }

            ArrayAdapter<String> adapter = new ArrayAdapter<>(mContext, android.R.layout.simple_list_item_1, displayList);
            listView.setAdapter(adapter);

            listView.setOnItemClickListener((parent, view, position, id) -> {
                Map<String, Object> item = favs.get(position);
                double lat = (Double) item.get("latitude");
                double lng = (Double) item.get("longitude");
                double alt = (Double) item.get("altitude");

                if (mListener != null) {
                    mListener.onPositionSelected(lng, lat, alt);
                }
                hideQuickFavs();
                updateCoordsDisplay(lat, lng);
            });
        }
    }

    public void updateCoordsDisplay(double lat, double lng) {
        this.mCurLat = lat;
        this.mCurLng = lng;
        if (mToolsView != null) {
            TextView txt = mToolsView.findViewById(R.id.tools_coords);
            if (txt != null) {
                txt.setText(String.format(Locale.getDefault(), "Lat: %.5f | Lng: %.5f", lat, lng));
            }
        }
    }

    private void updateJoystickSpeedLabel() {
        if (mJoystickView != null) {
            TextView txt = mJoystickView.findViewById(R.id.joystick_speed_label);
            if (txt != null) {
                txt.setText(String.format(Locale.getDefault(), "%.1f m/s", mCurrentSpeed));
            }
        }
    }

    // Gerenciamento de Janelas
    public void showBubble() {
        if (!isBubbleAttached && mBubbleView != null) {
            try {
                mWindowManager.addView(mBubbleView, mBubbleParams);
                isBubbleAttached = true;
            } catch (Exception e) {
                XLog.e("OVERLAY: Error adding bubble", e);
            }
        }
    }

    public void hideBubble() {
        if (isBubbleAttached && mBubbleView != null) {
            try {
                mWindowManager.removeViewImmediate(mBubbleView);
                isBubbleAttached = false;
            } catch (Exception e) {
                XLog.e("OVERLAY: Error removing bubble", e);
            }
        }
    }

    public void toggleToolsMenu() {
        if (isToolsAttached) {
            hideToolsMenu();
        } else {
            showToolsMenu();
        }
    }

    public void showToolsMenu() {
        if (!isToolsAttached && mToolsView != null) {
            try {
                mToolsParams.x = mBubbleParams.x + 30;
                mToolsParams.y = mBubbleParams.y;
                mWindowManager.addView(mToolsView, mToolsParams);
                isToolsAttached = true;
                updateCoordsDisplay(mCurLat, mCurLng);
            } catch (Exception e) {
                XLog.e("OVERLAY: Error showing tools", e);
            }
        }
    }

    public void hideToolsMenu() {
        if (isToolsAttached && mToolsView != null) {
            try {
                mWindowManager.removeViewImmediate(mToolsView);
                isToolsAttached = false;
            } catch (Exception e) {
                XLog.e("OVERLAY: Error hiding tools", e);
            }
        }
    }

    public void showJoystick() {
        if (!isJoystickAttached && mJoystickView != null) {
            try {
                mWindowManager.addView(mJoystickView, mJoystickParams);
                isJoystickAttached = true;
                updateJoystickSpeedLabel();
            } catch (Exception e) {
                XLog.e("OVERLAY: Error showing joystick", e);
            }
        }
    }

    public void hideJoystick() {
        if (isJoystickAttached && mJoystickView != null) {
            try {
                stopMovementTimer();
                mWindowManager.removeViewImmediate(mJoystickView);
                isJoystickAttached = false;
            } catch (Exception e) {
                XLog.e("OVERLAY: Error hiding joystick", e);
            }
        }
    }

    public void showQuickFavs() {
        if (!isFavsAttached && mFavsView != null) {
            try {
                loadFavoritesIntoList();
                mWindowManager.addView(mFavsView, mFavsParams);
                isFavsAttached = true;
            } catch (Exception e) {
                XLog.e("OVERLAY: Error showing favs", e);
            }
        }
    }

    public void hideQuickFavs() {
        if (isFavsAttached && mFavsView != null) {
            try {
                mWindowManager.removeViewImmediate(mFavsView);
                isFavsAttached = false;
            } catch (Exception e) {
                XLog.e("OVERLAY: Error hiding favs", e);
            }
        }
    }

    public void destroy() {
        hideQuickFavs();
        hideJoystick();
        hideToolsMenu();
        hideBubble();
        stopMovementTimer();
    }

    // Helper Draggable Touch Listener
    private class DraggableTouchListener implements View.OnTouchListener {
        private final WindowManager.LayoutParams params;
        private final View targetView;
        private int initialX, initialY;
        private float initialTouchX, initialTouchY;

        DraggableTouchListener(WindowManager.LayoutParams params, View targetView) {
            this.params = params;
            this.targetView = targetView;
        }

        @Override
        public boolean onTouch(View v, MotionEvent event) {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    initialX = params.x;
                    initialY = params.y;
                    initialTouchX = event.getRawX();
                    initialTouchY = event.getRawY();
                    return true;

                case MotionEvent.ACTION_MOVE:
                    params.x = initialX + (int) (event.getRawX() - initialTouchX);
                    params.y = initialY + (int) (event.getRawY() - initialTouchY);
                    if (targetView.getParent() != null) {
                        mWindowManager.updateViewLayout(targetView, params);
                    }
                    return true;
            }
            return false;
        }
    }
}
