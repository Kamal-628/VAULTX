# Third-Party Notices

The original source code of **VAULTX** is licensed under the [MIT License](LICENSE).
This file preserves required copyright notices, attributions, and license distinctions for third-party projects and dependencies referenced or used by VAULTX.

---

## Design & Architecture References

### My Purse (MIT License)
- **Source:** https://github.com/KartikSharma4448/My-Purse
- **License:** MIT License
- **Notice:** Wallet card carousel, card-flipping interaction, and document/storage design concepts were informed by My Purse. VAULTX does **not** include SQLCipher, OpenSSL, Media3/ExoPlayer, or My Purse branding assets.

```text
MIT License

Copyright (c) 2026 My Purse contributors

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

### Vaultly (CC BY-NC 4.0 — Concept Reference Only)
- **Source:** https://github.com/AshkanWatson/Vaultly
- **License:** Creative Commons Attribution-NonCommercial 4.0 International (CC BY-NC 4.0)
- **Clarification:** VAULTX's password manager, TOTP engine, password/passphrase/PIN generator (including its original 300-word vocabulary in `PasswordGenerator.kt`), security audit, CSV importer, backup codec, Google Drive REST v3 client, AutofillService, CredentialProviderService passkey implementation, and Jetpack Compose UI are **independent native Kotlin implementations**. **No Vaultly source code, wordlists, icons, or visual assets were copied into VAULTX.** Only high-level product feature concepts and Apple Passwords-style visual layout inspiration informed the design.

---

## Runtime Dependencies (Open-Source — Apache 2.0)

The following libraries are distributed under the **Apache License 2.0** (https://www.apache.org/licenses/LICENSE-2.0):

- **AndroidX libraries** (`activity-compose`, `compose-bom` / `ui` / `ui-tooling-preview` / `foundation` / `material3` / `material-icons-extended`, `lifecycle-runtime-ktx`, `lifecycle-runtime-compose`, `lifecycle-viewmodel-compose`, `room-runtime`, `room-ktx`, `room-compiler`, `biometric`, `credentials`) — Copyright © The Android Open Source Project
- **Kotlin Coroutines** (`org.jetbrains.kotlinx:kotlinx-coroutines-android`) — Copyright © JetBrains s.r.o. and Kotlin Programming Language contributors
- **Google Tink for Android** (`com.google.crypto.tink:tink-android`) — Copyright © Google LLC
- **Gradle Wrapper** (`gradlew`, `gradlew.bat`, `gradle/wrapper/*`) — Copyright © 2015–2021 the original authors

---

## Runtime Dependencies (Proprietary Binary SDKs)

The following binary SDKs are **not** covered by the MIT License and are subject to Google's respective license terms when compiled into a distributed APK:

- **Google ML Kit Text Recognition (bundled on-device Latin model)** (`com.google.mlkit:text-recognition:16.0.1`) — Governed by the Google ML Kit Terms of Service and Android Software Development Kit License Agreement.
- **Google Play Services Auth** (`com.google.android.gms:play-services-auth:21.3.0`) — Governed by the Android Software Development Kit License Agreement and Google APIs Terms of Service.

---

## Test-Only Dependencies

These libraries are used only during automated unit testing and are **not** packaged in release APKs:

- **JUnit 4** (`junit:junit:4.13.2`) — Eclipse Public License 1.0 (https://www.eclipse.org/legal/epl-v10.html)
- **JSON-java** (`org.json:json:20250517`) — Public Domain / JSON License (https://github.com/stleary/JSON-java)

---

## Original VAULTX Assets

- The VAULTX launcher icon resources (`app/src/main/res/mipmap-*`) and actual app screenshot presentation image (`screenshots/vaultx-overview.png`) belong to the VAULTX project.
