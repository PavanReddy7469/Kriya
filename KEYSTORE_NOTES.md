# Kriya Release Keystore Notes

The release APK is signed using `app/kriya-release.jks` configured via `local.properties`:

```properties
KEYSTORE_FILE=kriya-release.jks
KEYSTORE_PASSWORD=...
KEY_ALIAS=kriya
KEY_PASSWORD=...
```

> [!CAUTION]
> **Back up `app/kriya-release.jks` and your `local.properties` passwords in a secure offline location.**
> Both `*.jks` and `local.properties` are excluded in `.gitignore` and are NEVER committed to Git.
> If you lose this keystore, Android will reject future updates to the installed `com.pavan.kriya` app, and users would have to uninstall and reinstall a newly signed APK.
