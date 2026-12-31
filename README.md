# 🐣 جوجه VPN — اندروید

نسخه اندروید اول، ویندوز بعد (تصمیم جوجه). رابط فارسی راست‌چین، سبک برای Galaxy A21s و اینترنت کند.

## هسته‌ها
- **WireGuard** ✅ واقعی (کتابخانه رسمی) — کانفیگ `.conf` بچسبان و وصل شو.
- **sing-box** ⚠️ کانفیگ VLESS/REALITY، Trojan، Hysteria2، Shadowsocks ساخته و بررسی می‌شود؛ هسته بومی libbox قدم بعدی است (CORES.md). تا آن موقع خروجی در Karing کار می‌کند.
- **OpenVPN** ⚠️ فایل `.ovpn` بررسی می‌شود؛ هسته بومی قدم بعدی است.
- وارد کردن اشتراک (لینک subscription) و انتخاب خودکار هسته هم هست.
- هیچ کانفیگ یا رمزی داخل برنامه نیست. اتصال جعلی نداریم.

## بیلد
```bash
./gradlew assembleDebug   # یا از GitHub Actions: Build Joje VPN APK
```
APK دیباگ در `app/build/outputs/apk/debug/` ساخته می‌شود.

## Donate
SOL/USDT روی Solana به کیف پول جوجه:

`DQM8neQdx1rnCTsjQDJEj2gNrXjYoewkcVdvptoqm3c3`

Solana Pay: https://solana.com/pay?recipient=DQM8neQdx1rnCTsjQDJEj2gNrXjYoewkcVdvptoqm3c3

## نسخه ۰.۲.۰ — چندموتوره (ایده از MLM VPN)
ایده و فهرست موتورها از **MLM VPN** گرفته شده — توسعه‌دهنده اصلی: **mlmvpn**
(https://github.com/mlmvpn/mlmvpn_android) با مجوز GPLv3 و شرط ذکر منبع.
کد MLM کپی نشده؛ باینری‌های بومی‌اش هم در ریپویش نیست (فقط داخل APK ریلیز) و
سرورهای خودش redacted شده‌اند. ما ایده‌ها را خودمان بازپیاده کردیم:
کاتالوگ ۲۶ موتور/روش با وضعیت صادقانه، اسکات (تست و رتبه‌بندی همه کانفیگ‌ها و
آی‌پی‌های تمیز روی خط خودت)، پارسر VMess/TUIC، مسیریابی هوشمند ایران در خروجی
sing-box (دامنه .ir و آی‌پی خصوصی مستقیم).
