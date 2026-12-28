# 4user Sync

Ứng dụng Android: bấm một nút để đẩy nhiều thư mục ảnh vào một album trên Immich, rồi xóa bản trên điện thoại nếu muốn.
Kiến trúc và quy tắc code: xem [QUY-TAC.md](QUY-TAC.md).

- Android 11 trở lên. Đã test với Immich 1.132, 2.7 và 3.4.
- API key cần quyền: `asset.upload`, `album.read`, `album.create`, `albumAsset.create` (Immich 1.132 gọi quyền cuối là `album.addAsset`).

## Build

Cần JDK 17 trở lên và Android SDK 36, hoặc mở thư mục này bằng Android Studio.

```
./gradlew testDebugUnitTest lintRelease assembleRelease
```

File cài nằm ở `app/build/outputs/apk/release/`. Bản phát hành được ký bằng `4user-sync.jks` với mật khẩu trong `keystore.properties`. Hai file này không đưa lên git. **Hãy giữ kỹ:** mất chúng thì bản mới không cài đè lên bản cũ được.

## Cài thẳng vào điện thoại qua cáp USB

Bấm đúp `pc/tu-dong-cai.cmd` và để cửa sổ mở. Cứ có APK mới trong `releases/` là nó tự cài vào điện thoại. Lần đầu nó tải adb của Google vào `pc/platform-tools/`. Điện thoại cần bật Gỡ lỗi USB.

## Test với server thật

(Chỉ dùng server thử, test có tạo album và ảnh):

```
IMMICH_TEST_SERVERS="http://localhost:2283|API_KEY" ./gradlew testDebugUnitTest
```

Phông chữ Be Vietnam Pro theo giấy phép SIL Open Font License, xem `BeVietnamPro-OFL.txt`.
