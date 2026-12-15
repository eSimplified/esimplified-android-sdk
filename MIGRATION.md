# Migrating from 4.x to 5.0.0

This guide lists every breaking change in 5.0.0. The compiler catches most of them. Five are not caught by the compiler, and are marked **Not caught by the compiler**:

- the one-time sign-out from the storage change (section 3)
- plain reads that now throw instead of returning `null` or empty (section 8)
- `trackOrder` now throws (section 9)
- every repository method now throws only `SdkError` where 4.x let other exceptions through, and `loginWithRefreshToken` keeps the session on a server or network failure (section 4)
- payment, Mokafaa and refresh-token failures are now `SdkError`, so code that treats `SdkError` differently from other exceptions sees them on the `SdkError` side (section 4)

The full reference is [SDK_API_REFERENCE.md](SDK_API_REFERENCE.md).

## 1. Dependencies and build

Before:

```kotlin
implementation("io.github.esimplified:android-sdk:4.0.0")
implementation("io.insert-koin:koin-android:4.1.1")
```

After:

```kotlin
implementation("io.github.esimplified:android-sdk:5.0.0")
```

- The core SDK no longer depends on Koin. You do not need to declare Koin for the SDK.
- If you want the repositories in Koin, add `io.github.esimplified:android-sdk-koin:5.0.0`. It brings Koin 4.0.4. See section 2.
- The minimum API level is now 26. It was 28.
- The SDK is compiled for Kotlin 2.1. Your app needs Kotlin 2.1 or newer.
- The SDK no longer brings AndroidX Security Crypto (`androidx.security:security-crypto`). If your own code uses it, declare it yourself.

## 2. Repositories are properties on `EsimplifiedSdk`

Each of the 18 repositories is now a property, for example `EsimplifiedSdk.esimRepository` and `EsimplifiedSdk.userRepository`. Read them after `initialize`.

Before:

```kotlin
startKoin {
    modules(EsimplifiedSdk.koinModule())
}

class StoreViewModel(private val esimRepo: EsimRepository) : ViewModel()
```

After, without Koin:

```kotlin
class StoreViewModel(
    private val esimRepo: EsimRepository = EsimplifiedSdk.esimRepository,
) : ViewModel()
```

To keep using Koin, add the `android-sdk-koin` dependency. `koinModule()` is now an extension function in package `io.esimplified.sdk`, so files outside that package need one more import:

```kotlin
import io.esimplified.sdk.EsimplifiedSdk
import io.esimplified.sdk.koinModule

startKoin {
    modules(EsimplifiedSdk.koinModule())
}
```

The module now holds only the 18 repositories. It no longer provides `OkHttpClient`, `Json` or `SessionManager`. Use `EsimplifiedSdk.sessionManager` for the session. The SDK no longer exposes its `OkHttpClient` or `Json`.

## 3. Default storage moved to the Android Keystore

**Not caught by the compiler.**

The default `SecureStorageProvider` used AndroidX `EncryptedSharedPreferences`. It now uses the Android Keystore (AES-256-GCM, with HMAC-SHA256-hashed key names). Nothing is carried over from the old storage, and the old file is deleted.

- If your app relies on the default storage, every signed-in customer is signed out once after the update. Show your sign-in screen as usual.
- If you pass your own `storageProvider`, nothing changes.
- If the Keystore cannot be opened even after a wipe and one retry, `initialize` throws `SecureStorageInitException`, as before. The SDK is then not initialized: catch it and call `initialize` again with your own `storageProvider`.

## 4. Errors

| 4.x | 5.0.0 |
|---|---|
| `SdkError.NetworkError(statusCode, message, apiCode)` | `SdkError.ApiError(statusCode, message, apiCode)`. Same fields |
| `PaymentApiException(httpCode, type, message)` | `SdkError.ApiError`. `httpCode` is `statusCode`, `type` is `apiCode` |
| `PaymentApiException.TYPE_VALIDATION_ERROR` | Compare `apiCode` with `"VALIDATION_ERROR"` |
| `LoyaltyApiException(httpCode, message)` | `SdkError.ApiError`. `httpCode` is `statusCode` |
| `InvalidRefreshTokenException` | `SdkError.AuthenticationRequired` |

Before:

```kotlin
try {
    paymentsRepo.getPaymentIntent(request)
} catch (e: PaymentApiException) {
    if (e.type == PaymentApiException.TYPE_VALIDATION_ERROR) showValidation(e.message)
} catch (e: SdkError.NetworkError) {
    showError(e.message)
}
```

After:

```kotlin
try {
    paymentsRepo.getPaymentIntent(request)
} catch (e: SdkError.ApiError) {
    if (e.apiCode == "VALIDATION_ERROR") showValidation(e.message) else showError(e.message)
}
```

**Not caught by the compiler.** `PaymentApiException`, `LoyaltyApiException` and `InvalidRefreshTokenException` were not `SdkError` in 4.x. Their replacements are. If your app shows `SdkError.message` to the customer but shows its own text for any other exception, these failures now show the SDK's message instead of your text. For a rejected refresh token that message is "Authentication required". Check each `catch` that branches on `is SdkError`.

**Not caught by the compiler.** Every repository method now only throws `SdkError`, writes included. In 4.x a plain read could throw the original exception when the failure was not an API or network error, and writes such as `login`, `register`, `updateProfile`, `getPaymentIntent` and the Mokafaa calls let `UnknownHostException`, `SocketTimeoutException`, `SerializationException` and Retrofit's `HttpException` through. In 5.0.0 no connection is `SdkError.NoInternetConnection`, a server error is `SdkError.ApiError`, an unreadable response is `SdkError.DecodingError`, and anything else is `SdkError.Unknown` with the original as its `cause`. A `catch` for one of the old types no longer sees it; `SdkError` is an `IOException`, so a `catch (e: IOException)` still does. The one exception is `OrdersRepository.awaitSettlement`, which throws `IllegalArgumentException` when `interval` is zero or negative: a programming error, not a failure to handle at run time.

`loginWithRefreshToken` ends the session only when the server rejects the token with HTTP 400, 401 or 403, and then throws `SdkError.AuthenticationRequired`. In 4.x any non-2xx answer ended it. A 500 or a dropped connection now keeps the session and throws `SdkError.ApiError` or `SdkError.NoInternetConnection`, so do not send the customer to sign-in for those.

## 5. Profile methods moved to `UserRepository`

| 4.x | 5.0.0 |
|---|---|
| `authRepository.fetchProfile()` | `userRepository.fetchProfile()` |
| `authRepository.getUser()` | `userRepository.fetchProfile()` |
| `authRepository.updateCustomerProfile(firstName, lastName, phoneNumber, email, password)` | `userRepository.updateProfile(firstName, lastName, phoneNumber, email, password)`. Same parameters, all optional |
| `authRepository.updateProfile(email, firstName, lastName, phoneNumber, password)` | `userRepository.updateProfile(...)`. Use named arguments: the parameter order changed and `password` is now optional. It also re-fetches the customer after the write, as `updateCustomerProfile` did |
| `authRepository.updatePreferences(preferredLanguage, preferredCurrency)` | `userRepository.updatePreferences(preferredLanguage, preferredCurrency)` |
| `countryRepository.getUserLocation()` | `userRepository.getUserLocation()` |

`fetchProfile()` now returns `Customer`, not `Customer?`. When no customer is signed in it throws `SdkError.AuthenticationRequired` instead of returning `null`, as on iOS. Remove the `null` check and handle the error where you call it signed out.

Before:

```kotlin
authRepo.updateProfile(email = email, firstName = first, lastName = last, phoneNumber = phone, password = password)
```

After:

```kotlin
EsimplifiedSdk.userRepository.updateProfile(firstName = first, lastName = last, phoneNumber = phone, email = email, password = password)
```

## 6. `login` and `signInWithGoogle` return `GetTokenResponse`

Both used to return `Customer`. They now return the whole `GetTokenResponse`: the tokens, `user` and `newUser`. `user` is always set when the call returns.

`signInWithGoogleResponse` is removed. `signInWithGoogle` now returns what it returned.

Before:

```kotlin
val customer = authRepo.login(email, password)
val response = authRepo.signInWithGoogleResponse(email, firstName, lastName, fullName, phone, accountId, idToken)
```

After:

```kotlin
val customer = authRepo.login(email, password).user
val response = authRepo.signInWithGoogle(email, firstName, lastName, fullName, phone, accountId, idToken)
```

## 7. Other removed methods and settings

| Removed | Use instead |
|---|---|
| `esimRepository.updateEsimPrimaryStatus(iccid, isPrimary)` | `esimRepository.updateEsim(iccid, isPrimary = isPrimary)` |
| `packagesRepository.getPackages(destination, …)` | `packagesRepository.getPackagesPage(destination, …).packages`. Same endpoint and inputs |
| `packagesRepository.getPackagesResult(destination, …)` | `packagesRepository.getPackagesPageResult(destination, …)`, then `.value.packages` |
| `countryRepository.getCountriesBy(destination, …)` and `getCountriesByResult` | No direct replacement. Use `getCountries()` or `getPopularCountries()` and filter in your app, or `search(query)` |
| `userRepository.saveEsimSupportedPopupFlag`, `getEsimSupportedPopupFlag`, `saveEsimNotSupporterPopupFlag`, `getEsimNotSupportedPopupFlag` | Keep these flags in your app's own storage, such as `SharedPreferences` or DataStore |
| `TokenProvider` | Nothing. Nothing in the SDK used it. To renew tokens yourself, see `TokenRefresher` in section 13 |
| `SdkConfig(defaultCacheTtlSeconds = …)` | Delete the argument. It was never used. Per-call `cacheTTL`, `forceRefresh` and `enableCaching` still work |

Before:

```kotlin
val plans = packagesRepo.getPackages(Destination(code = "FR"))
```

After:

```kotlin
val plans = packagesRepo.getPackagesPage(Destination(code = "FR")).packages
```

## 8. Plain reads that now throw when there is no data

**Not caught by the compiler.**

These plain reads used to return `null` or an empty value when nothing was cached and the request failed. They now throw an `SdkError`:

- `fetchTerms`, `fetchPrivacy`, `fetchFaqs`. They now return a non-null `ContentDocument`.
- `fetchLocalization`
- `fetchPromos`
- `fetchDestinationFaqs`
- `getPackagesPage`

As with every cached plain read, they still return the cached copy if a refresh fails. Their `…Result` twins never throw.

Before:

```kotlin
val terms = faqRepo.fetchTerms("en") ?: return showError()
```

After:

```kotlin
val terms = try {
    faqRepo.fetchTerms("en")
} catch (e: SdkError) {
    return showError()
}
```

Or use the `…Result` twin, which returns `null` with the failure:

```kotlin
val terms = faqRepo.fetchTermsResult("en").value ?: return showError()
```

## 9. `trackOrder` throws on failure

**Not caught by the compiler.**

`ordersRepository.trackOrder(orderUuid)` used to swallow every error. It now throws an `SdkError` when the call fails. The order itself is not affected, so catch and log it.

```kotlin
try {
    ordersRepo.trackOrder(orderUuid)
} catch (e: SdkError) {
    log(e)
}
```

## 10. Vouchers and gift cards return the response directly

`redeemVoucher`, `previewGiftCard` and `redeemGiftCard` used to return Kotlin `Result`. They now return the response and throw an `SdkError` on failure.

Before:

```kotlin
vouchersRepo.redeemVoucher(code)
    .onSuccess { show(it) }
    .onFailure { showError(it) }
```

After:

```kotlin
try {
    show(vouchersRepo.redeemVoucher(code))
} catch (e: SdkError) {
    showError(e)
}
```

## 11. Typed transaction type and OTP purpose

`payWithStoredPaymentMethod` and `startSmartPayPayment` take `transactionType: TransactionType` instead of a `String`. The values are `TransactionType.BUY` and `TransactionType.TOP_UP`.

`initiateMokafaaOtp` takes `purpose: MokafaaOtpPurpose` instead of a `String`. The values are `MokafaaOtpPurpose.ENROLLMENT` and `MokafaaOtpPurpose.CHECKOUT`. The `MokafaaOtpInitiateRequest.Purpose` constants are removed.

Before:

```kotlin
paymentsRepo.payWithStoredPaymentMethod(cardId, PaymentRequest.Type.TOP_UP, packageTypeId, iccid)
loyaltyRepo.initiateMokafaaOtp(MokafaaOtpInitiateRequest.Purpose.ENROLLMENT)
```

After:

```kotlin
paymentsRepo.payWithStoredPaymentMethod(cardId, TransactionType.TOP_UP, packageTypeId, iccid)
loyaltyRepo.initiateMokafaaOtp(MokafaaOtpPurpose.ENROLLMENT)
```

`PaymentRequest.Type` is unchanged. Keep using it when you build a `PaymentRequest` yourself.

## 12. If you implement the repository interfaces

This only matters for your own implementations and test fakes.

- Interface methods no longer have default bodies that throw "not implemented". This covers the `PaymentsRepository` methods, `OrdersRepository.getOrderInvoice`, and `VouchersRepository.previewGiftCard` and `redeemGiftCard`. Implement each one.
- `fetchTerms`, `fetchPrivacy`, `fetchFaqs`, `fetchLocalization` and `fetchPromos` no longer have default bodies. Implement them.
- Add `OrdersRepository.getOrdersPage` and the four `UserRepository` methods.
- Delete overrides of the methods removed in sections 5, 6 and 7, and update the signatures changed in sections 6, 10 and 11.
- The `…Result` twins that keep a default body no longer throw when the plain read throws. They return the failure as `RepositoryResult.failure` with an empty list, `null` or `PackagesPage()` as the value.

## 13. New in 5.0.0

No action needed. These are additions.

- `EsimplifiedSdk.VERSION`, the SDK version as a string.
- `initialize(..., tokenRefresher = …)`. An optional `TokenRefresher` that renews tokens through your own backend instead of `POST auth/token/`. Without it, renewal works as before. See [SDK_API_REFERENCE.md](SDK_API_REFERENCE.md#renewing-tokens-through-your-own-backend).
- `ordersRepository.getOrdersPage(limit, offset, withLoyaltyPoints, forceRefresh, cacheTTL)`, a plain read next to `getOrdersPageResult`.
- `VerifyEmailResponse.newlyVerified: Boolean?`.
