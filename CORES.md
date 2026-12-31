# هسته‌ها — وضعیت صادقانه

| هسته | وضعیت در APK | روش‌ها |
|---|---|---|
| **WireGuard** | ✅ واقعی — کتابخانه رسمی `com.wireguard.android:tunnel` (GoBackend) | کانفیگ `.conf` |
| **sing-box** | ⚠️ ساخت/بررسی کانفیگ واقعی، هسته بومی libbox هنوز نیست | VLESS/REALITY، Trojan، Hysteria2، Shadowsocks، VMess(به‌زودی در پارسر) |
| **OpenVPN** | ⚠️ وارد کردن/بررسی `.ovpn` واقعی، هسته بومی هنوز نیست | فایل `.ovpn` |

## چرا libbox داخل APK نیست؟
sing-box روی Maven Central آرتیفکت رسمی ندارد و در ریلیزهای GitHub هم `libbox.aar` نیست
(بررسی شد: v1.14.13 فقط APK آماده SFA و باینری دارد). باید با gomobile ساخته شود:

```bash
# نیاز: Go + Android NDK
git clone https://github.com/SagerNet/sing-box
cd sing-box && make lib_android   # خروجی: libbox.aar
cp libbox.aar ../joje-vpn/android/app/libs/
```
بعد در `app/build.gradle.kts` خط `implementation(files("libs/libbox.aar"))` را فعال کن و
`PlatformInterface` را در `JojeVpnService` پیاده کن (TODO در کد مشخص است).
ورک‌فلوی GitHub Actions همین مراحل را خودکار انجام می‌دهد (مرحله libbox اختیاری/continue-on-error).

## OpenVPN
ics-openvpn روی Maven نیست و بیلد jitpack ناپایدار است. مسیر درست: vendor کردن ماژول
ics-openvpn یا AAR مربوط به openvpn3 و وصل کردن `OpenVPNService` آن. تا آن موقع برنامه
فایل را بررسی می‌کند و صادقانه می‌گوید هسته نیست — اتصال جعلی نمی‌سازد.

## بقیه هسته‌های معروف (برنامه آینده)
- **Xray-core** (VLESS/REALITY) — جایگزین sing-box، با gomobile مشابه libbox.
- **Hysteria2 / TUIC** — داخل sing-box هستند، هسته جدا لازم نیست.
- **Psiphon / Lantern / Tor Snowflake / Proton Stealth / Ceno** — برنامه جدا می‌مانند؛
  از قبل نصب و تست شوند (فایل آمادگی نت ملی).

## MLM VPN (بررسی ۲۰۲۶-۱۲-۳۱)
GPLv3 + ذکر منبع اجباری (mlmvpn). موتورها: Xray، WARP/MASQUE/AmneziaWG،
Psiphon، Tor، Geph، Lantern، URnetwork، Proton/Windscribe/FENIX با اکانت خودت،
Outline، OpenVPN، پنل Cloudflare، Config Studio، اسکنر آی‌پی تمیز، Scout،
موتور تطبیقی FLUX/MAE، Game Booster، پیام‌رسان Gereh. باینری بومی در ریپو نیست.
در جوجه VPN: کاتالوگ + اسکات + VMess/TUIC + مسیریابی ایران بازپیاده شد؛
بقیه با اکانت/برنامه جدا یا در برنامه آینده‌اند و در کاتالوگ صادقانه مشخص‌اند.

## نقشه مرحله‌ای (جوجه: دو تا هسته، دو تا هسته — ۲۰۲۶-۱۲-۳۱)
- **مرحله ۱ (این نسخه 0.3.0):** sing-box/libbox + OpenVPN
  - ۱A: `LibboxBridge` واقعی با الگوی MLM (prepare → TUN fd + protect)،
    API upstream بررسی‌شده (`Libbox.newCommandServer`، `openTun`،
    `autoDetectInterfaceControl`). AAR با gomobile/sing-ffi در CI ساخته
    می‌شود (NDK 28، فقط arm64، خروجی `build/ffi/libbox.aar`)؛ محلی روی
    این VM ممکن نیست (Go/NDK نیست، RAM کم). با AAR، BPB داخل اپ وصل می‌شود.
    نکته: sing-box تگ `with_openvpn` هم دارد.
  - ۱B: `OpenVpnBridge` — اعتبارسنجی عمیق .ovpn + تشخیص هسته بومی
    (openvpn3 MPL-2.0 مثل MLM / ics-openvpn GPLv2)؛ ساخت AAR در CI قدم بعدی.
- **مرحله ۲:** WARP (از راه sing-box/WireGuard) + Xray یا AmneziaWG
- **مرحله ۳:** Psiphon/Tor جاسازی (سنگین) یا Geph/Lantern — با تصمیم جوجه
حجم: ۳.۴ مگ → با libbox حدود ۲۰ مگ (arm64) → با OpenVPN حدود ۲۵ مگ.
