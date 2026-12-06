# monerujo (libmonerujo.so + com.m2049r.xmrwallet.model.*)

- Kaynak: https://github.com/m2049r/xmrwallet etiketi v4.1.7
- İkili: resmi sürüm varlığı `monerujo-4x1x7_universal.apk` (30084252 bayt, sha256 0b31ad7f0b1f677daa6dfeff95730241222467c33c4465469c7a0d820beb260a) içinden çıkarılan `lib/<abi>/libmonerujo.so` ve `libc++_shared.so`.
- Lisans: monerujo Apache License 2.0 (LICENSE). İçerdiği Monero (wallet2) BSD-3-Clause; libc++ (LLVM) Apache-2.0 WITH LLVM-exception; Boost BSL-1.0; OpenSSL/libsodium kendi izin verici lisansları.
- Turan Asistan'ın Java model sınıflarındaki değişiklikler: Timber günlük çağrıları boş deyime çevrildi, ağ 1.7.0'da stagenet'e, 1.8.1'de ANA AĞA sabitlendi; data/util/ledger/service altında JNI_OnLoad için asgari yer tutucular eklendi.

| Dosya | sha256 |
|---|---|
| arm64-v8a/libmonerujo.so | e8f95ce80e1adec53f6efa78d39280f648b19119c79368b72a7d5e6446d7c80c |
| armeabi-v7a/libmonerujo.so | 4bf3f325d1809715a389aa4603d02b6a3c7a864103b47cdc547852b104e85498 |
| x86_64/libmonerujo.so | b6061aaa20ff8f3b2b8f58eba8cf330111e943d484174e8832443fb6f88521e8 |
| arm64-v8a/libc++_shared.so | cbf48c05fd429d280da9947a3e59623bc2918a4522e47335330b3fac8bc4c4e1 |
| armeabi-v7a/libc++_shared.so | 2eea1a2b0a983dc53ff1caf994789c7c37046c9e22c50e503b8f001bc764a688 |
| x86_64/libc++_shared.so | 73554239dda5ee6589ac66b341067a0a4ea1b646298d9e3349ff632b44a37573 |
