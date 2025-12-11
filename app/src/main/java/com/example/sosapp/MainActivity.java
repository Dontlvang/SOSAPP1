package com.example.sosapp;

import android.Manifest;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.location.Location;
import android.net.Uri;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.util.Log;
import android.widget.Button;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;

public class MainActivity extends AppCompatActivity {

    private FusedLocationProviderClient fusedLocationClient;

    private static final int PERMISSION_REQUEST_CODE = 100;
    private static final int PICK_CONTACT_REQUEST = 101;

    // номер по умолчанию (если ещё ничего не выбрали)
    private String[] sosNumbers = {"+77474002587", "+77474002587", "+77474002587"};

    private SharedPreferences sosPrefs;
    private static final String PREF_SOS_NUMBERS = "sos_numbers_0"; // хранить только первый номер

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        sosPrefs = getSharedPreferences("SOSApp", MODE_PRIVATE);
        loadSOSNumber();   // загружаем сохранённый номер, если есть [web:51]

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);

        Button sosButton = findViewById(R.id.buttonSOS);
        sosButton.setOnClickListener(v -> checkPermissionsAndSendSOS());

        Button addContactButton = findViewById(R.id.buttonAddContact);
        addContactButton.setOnClickListener(v -> pickContact());
    }

    // ---------- Загрузка/сохранение номера ----------

    private void loadSOSNumber() {
        String saved = sosPrefs.getString(PREF_SOS_NUMBERS, null);
        if (saved != null && !saved.isEmpty()) {
            sosNumbers[0] = saved;
        }
    }

    private void saveSOSNumber(String number) {
        sosPrefs.edit().putString(PREF_SOS_NUMBERS, number).apply();
        sosNumbers[0] = number;
    }

    // ---------- Выбор контакта ----------

    private void pickContact() {
        // Проверяем READ_CONTACTS при необходимости
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(
                    this,
                    new String[]{Manifest.permission.READ_CONTACTS},
                    PICK_CONTACT_REQUEST
            );
            return;
        }

        Intent intent = new Intent(Intent.ACTION_PICK,
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI);  // сразу список телефонов [web:21]
        startActivityForResult(intent, PICK_CONTACT_REQUEST);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PICK_CONTACT_REQUEST && resultCode == RESULT_OK && data != null) {
            Uri contactUri = data.getData();
            if (contactUri == null) return;

            String[] projection = {ContactsContract.CommonDataKinds.Phone.NUMBER};
            Cursor cursor = getContentResolver().query(contactUri, projection, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER);
                String phoneNumber = cursor.getString(idx);
                cursor.close();

                if (phoneNumber != null && !phoneNumber.isEmpty()) {
                    saveSOSNumber(phoneNumber);
                    Toast.makeText(this, "SOS контакт: " + phoneNumber, Toast.LENGTH_SHORT).show();
                }
            }
        }
    }

    // ---------- Разрешения и SOS ----------

    private void checkPermissionsAndSendSOS() {
        String[] permissions = {
                Manifest.permission.CALL_PHONE,
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
        };

        boolean allGranted = true;
        for (String perm : permissions) {
            if (ActivityCompat.checkSelfPermission(this, perm) != PackageManager.PERMISSION_GRANTED) {
                allGranted = false;
                break;
            }
        }

        if (!allGranted) {
            ActivityCompat.requestPermissions(this, permissions, PERMISSION_REQUEST_CODE);
        } else {
            sendSOS();
        }
    }

    private void sendSOS() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
                ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {

            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION},
                    PERMISSION_REQUEST_CODE);
            return;
        }

        fusedLocationClient.getLastLocation()
                .addOnSuccessListener(location -> {
                    if (location != null) {
                        sendMessageWithLocation(location);
                    } else {
                        requestNewLocation();
                    }
                })
                .addOnFailureListener(e ->
                        Toast.makeText(this, "Ошибка получения геоданных", Toast.LENGTH_SHORT).show());
    }

    private void requestNewLocation() {
        LocationRequest locationRequest = LocationRequest.create();
        locationRequest.setPriority(LocationRequest.PRIORITY_HIGH_ACCURACY);
        locationRequest.setInterval(1000);
        locationRequest.setFastestInterval(500);
        locationRequest.setNumUpdates(1);

        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
                ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return;
        }

        fusedLocationClient.requestLocationUpdates(locationRequest, new LocationCallback() {
            @Override
            public void onLocationResult(LocationResult locationResult) {
                Location location = locationResult.getLastLocation();
                if (location != null) {
                    sendMessageWithLocation(location);
                } else {
                    sendSMS(sosNumbers[0], "SOS! Не удалось определить местоположение.");
                    makeCall(sosNumbers[0]);
                }
                fusedLocationClient.removeLocationUpdates(this);
            }
        }, getMainLooper());
    }

    private void sendMessageWithLocation(Location location) {
        double lat = location.getLatitude();
        double lon = location.getLongitude();
        String message = "SOS! Мое местоположение: https://maps.google.com/?q=" + lat + "," + lon;

        if (sosNumbers.length > 0) {
            sendSMS(sosNumbers[0], message);
            makeCall(sosNumbers[0]);
        }
    }

    private void sendSMS(String phoneNumber, String message) {
        try {
            Intent intent = new Intent(Intent.ACTION_SENDTO);
            intent.setData(Uri.parse("smsto:" + phoneNumber));
            intent.putExtra("sms_body", message);
            startActivity(intent);
        } catch (Exception e) {
            Log.e("SOSAPP", "Ошибка открытия SMS", e);
            Toast.makeText(this, "Не удалось открыть SMS", Toast.LENGTH_SHORT).show();
        }
    }

    private void makeCall(String phoneNumber) {
        try {
            Intent callIntent = new Intent(Intent.ACTION_CALL);
            callIntent.setData(Uri.parse("tel:" + phoneNumber));
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
                startActivity(callIntent);
            }
        } catch (Exception e) {
            Log.e("SOSAPP", "Ошибка звонка на: " + phoneNumber, e);
            Toast.makeText(this, "Ошибка звонка", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        if (requestCode == PERMISSION_REQUEST_CODE) {
            boolean allGranted = true;
            for (int result : grantResults) {
                if (result != PackageManager.PERMISSION_GRANTED) {
                    allGranted = false;
                    break;
                }
            }
            if (allGranted) {
                sendSOS();
            } else {
                Toast.makeText(this, "Разрешения не предоставлены", Toast.LENGTH_SHORT).show();
            }
        } else if (requestCode == PICK_CONTACT_REQUEST) {
            // повторно вызываем выбор контакта, если юзер только что дал READ_CONTACTS
            boolean readGranted = false;
            for (int i = 0; i < permissions.length; i++) {
                if (Manifest.permission.READ_CONTACTS.equals(permissions[i]) &&
                        grantResults[i] == PackageManager.PERMISSION_GRANTED) {
                    readGranted = true;
                    break;
                }
            }
            if (readGranted) {
                pickContact();
            } else {
                Toast.makeText(this, "Доступ к контактам не предоставлен", Toast.LENGTH_SHORT).show();
            }
        }
    }
}
