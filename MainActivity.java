package id.jamsaya;

import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.util.Base64;
import android.webkit.*;
import java.io.OutputStream;
import java.util.*;

@SuppressWarnings({"MissingPermission", "deprecation"})
public class MainActivity extends Activity {
  WebView web;
  BluetoothGatt gatt;
  ValueCallback<Uri[]> picker;
  boolean scanning;

  protected void onCreate(Bundle b) {
    super.onCreate(b);
    web = new WebView(this);
    web.getSettings().setJavaScriptEnabled(true);
    web.getSettings().setDomStorageEnabled(true);
    web.addJavascriptInterface(this, "Android");
    web.setWebChromeClient(new WebChromeClient() {
      public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
        if (picker != null) picker.onReceiveValue(null);
        picker = cb;
        startActivityForResult(p.createIntent(), 1);
        return true;
      }
    });
    web.loadUrl("file:///android_asset/jam-saya.html");
    setContentView(web);
  }

  protected void onActivityResult(int req, int res, Intent data) {
    if (req == 1 && picker != null) {
      picker.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data));
      picker = null;
    }
  }

  void status(String s) {
    runOnUiThread(() -> web.evaluateJavascript(
        "document.getElementById('status').textContent=" + org.json.JSONObject.quote(s), null));
  }

  @JavascriptInterface
  public void connect() { runOnUiThread(this::scan); }

  void scan() {
    String[] need = Build.VERSION.SDK_INT >= 31
        ? new String[]{Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT}
        : new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
    for (String p : need)
      if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) {
        requestPermissions(need, 2);
        status("Izinkan akses, lalu ketuk Hubungkan jam lagi.");
        return;
      }
    BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
    if (a == null || !a.isEnabled()) { status("Nyalakan Bluetooth dulu."); return; }
    if (scanning) return;
    scanning = true;
    Map<String, BluetoothDevice> found = new LinkedHashMap<>();
    for (BluetoothDevice d : a.getBondedDevices()) found.put(d.getName() + "\n" + d.getAddress(), d);
    ScanCallback cb = new ScanCallback() {
      public void onScanResult(int type, ScanResult r) {
        BluetoothDevice d = r.getDevice();
        if (d.getName() != null) found.put(d.getName() + "\n" + d.getAddress(), d);
      }
    };
    BluetoothLeScanner sc = a.getBluetoothLeScanner();
    sc.startScan(cb);
    status("Mencari jam...");
    new Handler(Looper.getMainLooper()).postDelayed(() -> {
      scanning = false;
      if (a.isEnabled()) sc.stopScan(cb);
      if (isFinishing()) return;
      if (found.isEmpty()) { status("Jam tidak ditemukan."); return; }
      String[] names = found.keySet().toArray(new String[0]);
      new AlertDialog.Builder(this).setTitle("Pilih jam")
          .setItems(names, (dialog, i) -> open(found.get(names[i]))).show();
    }, 6000);
  }

  void open(BluetoothDevice d) {
    if (gatt != null) gatt.close();
    status("Menghubungkan...");
    gatt = d.connectGatt(this, false, new BluetoothGattCallback() {
      public void onConnectionStateChange(BluetoothGatt g, int code, int state) {
        if (state == BluetoothProfile.STATE_CONNECTED) g.discoverServices();
        else { status("Jam terputus."); g.close(); }
      }
      public void onServicesDiscovered(BluetoothGatt g, int code) {
        status("Terhubung ke " + d.getName());
        BluetoothGattService s = g.getService(uuid("180f"));
        if (s != null) {
          BluetoothGattCharacteristic ch = s.getCharacteristic(uuid("2a19"));
          if (ch != null) g.readCharacteristic(ch);
        }
      }
      public void onCharacteristicRead(BluetoothGatt g, BluetoothGattCharacteristic ch, int code) {
        if (code == BluetoothGatt.GATT_SUCCESS)
          status("Terhubung ke " + d.getName() + ", baterai " + (ch.getValue()[0] & 255) + "%");
      }
    }, BluetoothDevice.TRANSPORT_LE);
  }

  static UUID uuid(String id) { return UUID.fromString("0000" + id + "-0000-1000-8000-00805f9b34fb"); }

  @JavascriptInterface
  public void save(String url) {
    try {
      ContentValues v = new ContentValues();
      v.put(MediaStore.Images.Media.DISPLAY_NAME, "tampilan-" + System.currentTimeMillis() + ".png");
      v.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
      Uri u = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
      try (OutputStream o = getContentResolver().openOutputStream(u)) {
        o.write(Base64.decode(url.substring(url.indexOf(',') + 1), Base64.DEFAULT));
      }
      status("Gambar tersimpan di galeri.");
    } catch (Exception e) { status("Gambar gagal disimpan."); }
  }

  protected void onDestroy() {
    if (gatt != null) gatt.close();
    super.onDestroy();
  }
}
