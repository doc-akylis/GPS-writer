package com.zcshou.database;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import com.elvishew.xlog.XLog;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class DataBaseFavorites extends SQLiteOpenHelper {
    public static final String TABLE_NAME = "Favorites";
    public static final String COL_ID = "id";
    public static final String COL_NAME = "name";
    public static final String COL_LATITUDE = "latitude";
    public static final String COL_LONGITUDE = "longitude";
    public static final String COL_ALTITUDE = "altitude";
    public static final String COL_TIMESTAMP = "timestamp";

    private static final int DB_VERSION = 1;
    private static final String DB_NAME = "Favorites.db";

    private static final String CREATE_TABLE = "CREATE TABLE IF NOT EXISTS " + TABLE_NAME + " (" +
            COL_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, " +
            COL_NAME + " TEXT NOT NULL, " +
            COL_LATITUDE + " REAL NOT NULL, " +
            COL_LONGITUDE + " REAL NOT NULL, " +
            COL_ALTITUDE + " REAL NOT NULL, " +
            COL_TIMESTAMP + " BIGINT NOT NULL)";

    public DataBaseFavorites(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL(CREATE_TABLE);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        db.execSQL("DROP TABLE IF EXISTS " + TABLE_NAME);
        onCreate(db);
    }

    public long addFavorite(String name, double lat, double lng, double alt) {
        try {
            SQLiteDatabase db = this.getWritableDatabase();
            ContentValues cv = new ContentValues();
            cv.put(COL_NAME, name);
            cv.put(COL_LATITUDE, lat);
            cv.put(COL_LONGITUDE, lng);
            cv.put(COL_ALTITUDE, alt);
            cv.put(COL_TIMESTAMP, System.currentTimeMillis());
            return db.insert(TABLE_NAME, null, cv);
        } catch (Exception e) {
            XLog.e("FAVORITES: Error inserting favorite", e);
            return -1;
        }
    }

    public boolean deleteFavorite(long id) {
        try {
            SQLiteDatabase db = this.getWritableDatabase();
            int rows = db.delete(TABLE_NAME, COL_ID + " = ?", new String[]{String.valueOf(id)});
            return rows > 0;
        } catch (Exception e) {
            XLog.e("FAVORITES: Error deleting favorite", e);
            return false;
        }
    }

    public List<Map<String, Object>> getAllFavorites() {
        List<Map<String, Object>> list = new ArrayList<>();
        SQLiteDatabase db = this.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.query(TABLE_NAME, null, null, null, null, null, COL_TIMESTAMP + " DESC");
            if (cursor != null && cursor.moveToFirst()) {
                do {
                    Map<String, Object> item = new HashMap<>();
                    item.put("id", cursor.getLong(cursor.getColumnIndexOrThrow(COL_ID)));
                    item.put("name", cursor.getString(cursor.getColumnIndexOrThrow(COL_NAME)));
                    item.put("latitude", cursor.getDouble(cursor.getColumnIndexOrThrow(COL_LATITUDE)));
                    item.put("longitude", cursor.getDouble(cursor.getColumnIndexOrThrow(COL_LONGITUDE)));
                    item.put("altitude", cursor.getDouble(cursor.getColumnIndexOrThrow(COL_ALTITUDE)));
                    item.put("timestamp", cursor.getLong(cursor.getColumnIndexOrThrow(COL_TIMESTAMP)));
                    list.add(item);
                } while (cursor.moveToNext());
            }
        } catch (Exception e) {
            XLog.e("FAVORITES: Error querying favorites", e);
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return list;
    }
}
