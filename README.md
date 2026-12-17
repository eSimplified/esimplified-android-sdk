# eSimplified Android SDK

[![CI](https://github.com/eSimplified/esimplified-android-sdk/actions/workflows/ci.yml/badge.svg)](https://github.com/eSimplified/esimplified-android-sdk/actions/workflows/ci.yml)
[![Maven Central](https://img.shields.io/maven-central/v/io.github.esimplified/android-sdk)](https://central.sonatype.com/artifact/io.github.esimplified/android-sdk)
[![API](https://img.shields.io/badge/API-26%2B-brightgreen)](https://android-arsenal.com/api?level=26)
[![Kotlin](https://img.shields.io/badge/kotlin-2.2.20-blue)](https://kotlinlang.org)
[![License](https://img.shields.io/badge/license-Proprietary-blue)](LICENSE)

Kotlin SDK for integrating the eSimplified eSIM platform into Android applications. Provides typed repository interfaces for authentication, eSIM management, package browsing, orders, payments, and more. All networking, authentication, and token management are handled internally -- consuming apps interact only with clean Kotlin interfaces.

**Coordinates:** `io.github.esimplified:android-sdk:5.0.0`, plus the optional Koin add-on `io.github.esimplified:android-sdk-koin:5.0.0`

**Integration guide (PDF):** [docs/eSimplified-Android-SDK-integration-guide.pdf](docs/eSimplified-Android-SDK-integration-guide.pdf) shows the journey as slides, from install to a working eSIM store, and ends with a list of every repository.

**Documentation for each release (PDF):** [docs/releases](docs/releases/README.md) has one folder per SDK version, with the full documentation and the integration guide for that version.

That is the version this README describes. It is a major release. Repositories are now properties on `EsimplifiedSdk` and Koin is optional, the default token storage moved to the Android Keystore, errors are one `SdkError` type, and several methods moved or were removed. [MIGRATION.md](MIGRATION.md) lists every breaking change with a before and after.

## What the SDK covers

What you get without writing any networking, token handling, or caching of your own. Each area maps to one repository interface, which you read from `EsimplifiedSdk` (for example `EsimplifiedSdk.esimRepository`).

| Area | What it does | Repository |
|---|---|---|
| **Authentication** | Email/password login, Google sign-in, registration, password reset and change, email verification, account deletion, logout. Access and refresh tokens are stored encrypted with the Android Keystore and renewed automatically, or through your own backend | `AuthRepository` |
| **Profile** | Read the customer, update profile fields, set language and currency, resolve the customer's country from their IP | `UserRepository` |
| **Countries and destinations** | Browse and search the destination catalogue | `CountryRepository` |
| **Packages** | List data plans for a destination, list top-up plans for an eSIM the customer already owns, check stock before selling | `PackagesRepository` |
| **Orders** | Order history, full order detail including the QR code, and conversion tracking after a purchase completes | `OrdersRepository` |
| **Payments** | Create a Stripe payment intent or checkout session, or start a SmartPay hosted checkout. You confirm a Stripe payment with Stripe's own Android SDK and the customer pays SmartPay in a browser — this SDK does not handle card data | `PaymentsRepository` |
| **eSIM provisioning and install** | List active and archived eSIMs, fetch one by ICCID, read usage and expiry per package, rename, archive, set primary, toggle auto top-up. Exposes the SM-DP+ address and activation code needed for a direct Android install | `EsimRepository` |
| **Vouchers** | Redeem a voucher code or an InComm gift-card PIN | `VouchersRepository` |
| **Promo codes** | Apply, read and remove a checkout promo code | `PromoCodeRepository` |
| **Loyalty (Kreds)** | Read the points balance and quote a package price with points applied | `LoyaltyRepository` |
| **Mokafaa** | SMS OTP enrollment and checkout burn against the Mokafaa points programme | `LoyaltyRepository` |
| **Visa rewards** | Eligibility iframe, token verification, and reward activation | `VisaRewardsRepository` |
| **Notifications** | Read and update the customer's per-channel notification preferences. Delivery itself is your app's job | `NotificationRepository` |
| **FAQ and support** | Destination FAQs, plus terms, privacy and general FAQs as structured documents | `FaqAndSupportRepository` |
| **Localization** | The currencies and languages the tenant supports, so those lists change without an app release | `LocalizationRepository` |
| **Themes** | Per-page and per-destination imagery and accent colours served by the API, so branding changes without an app release | `ThemeRepository` |
| **Store reviews** | Aggregate store rating, review list and per-star statistics | `StoreReviewRepository` |

Cross-cutting, and free: every list and detail read is cached with a per-repository TTL and can serve a stale copy when the device is offline (see [Caching and offline reads](#caching-and-offline-reads)); every money field is a server-verbatim `String` so a rendered price is exactly the price the server sent (see [Money fields](#money-fields)).

Not covered: the SDK does not install eSIM profiles, render any UI, confirm Stripe payments, or deliver push notifications. It gives you the data and credentials those steps need.

## Requirements

- Android `minSdk 26` (Android 8.0)
- **Java 17** — the AAR ships class file version 61, so your module needs `compileOptions` (and Kotlin `jvmTarget`) set to 17 and a JDK 17 or newer build. The AAR sets no `compileSdk` floor, so any `compileSdk` that supports `minSdk 26` will link
- Kotlin 2.1 or newer. The SDK is compiled with Kotlin language and API version 2.1 and depends on `kotlin-stdlib` 2.1.21
- No dependency injection framework. If your app uses [Koin](https://insert-koin.io/), the optional `android-sdk-koin` add-on puts the repositories in your Koin graph
- The **`INTERNET` permission** in your app manifest (see below)

### Manifest

The SDK's own manifest does not declare any permission, so the `INTERNET` permission must come from your app. Without it Android refuses the socket with a `SecurityException`. The call fails with `SdkError.Unknown`, thrown from a plain read and reported as `failure` on a `…Result` read. OkHttp also rethrows the `SecurityException` on its own background thread, where nothing catches it, and Android ends the process on an uncaught exception, so declare the permission:

```xml
<!-- AndroidManifest.xml (app) -->
<uses-permission android:name="android.permission.INTERNET" />
```

Nothing else is required. The SDK registers no components, needs no `Application` subclass of its own, and asks for no runtime permissions.

One thing the SDK's manifest does contribute, and which the merger will fold into your app: a `com.google.android.backup.api_key` `<meta-data>` entry with the value `unused`. If your app declares that same key with a different value, resolve the merge conflict with `tools:replace="android:value"` on your own entry.

## Prerequisites

To use the SDK you need credentials issued by eSimplified:

- **`clientName`** — your registered brand identifier (used to build your API base URL)
- **`clientId`** — your OAuth2 client ID
- **`clientSecret`** — your OAuth2 client secret
- **`awsWafToken`** — your AWS WAF validation token, sent as the `x-auth-validation` header. It defaults to `""` in `SdkConfig`, so the SDK will compile and run without it, but requests will be rejected wherever the WAF is enforcing. A `customHeadersProvider` returning `x-auth-validation` overrides it per request

Contact eSimplified to obtain these before integrating. See [Support](#support) below.

## Installation

The SDK is published to Maven Central. No extra repositories or authentication needed.

```kotlin
// build.gradle.kts (app)
dependencies {
    implementation("io.github.esimplified:android-sdk:5.0.0")
}

android {
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }   // or the kotlin { compilerOptions { } } equivalent
}
```

Maven Central is included by default in all Gradle projects. No changes to `settings.gradle.kts` required.

Everything else the SDK needs — Retrofit, OkHttp, kotlinx.serialization, kotlinx.coroutines — arrives transitively at runtime and does not need declaring unless your own code uses it directly. Token storage uses the Android Keystore, which is part of the platform.

If your app uses Koin, you can also add the optional add-on, which provides `EsimplifiedSdk.koinModule()`. It brings `koin-core` 4.0.4 as an `api` dependency; keep your own Koin artifacts on a compatible 4.x version:

```kotlin
dependencies {
    implementation("io.github.esimplified:android-sdk-koin:5.0.0")
}
```

> **Upgrading from 4.x?** Read [MIGRATION.md](MIGRATION.md) before you bump the version.
>
> **Upgrading from 1.x?** 2.0 changes the type of every money field, makes several model fields nullable, and removes seven unused request types. Also read [Migrating from 1.x to 2.0](#migrating-from-1x-to-20).

## Versioning

The SDK follows semantic versioning, and Gradle pins you to an exact version. `implementation("io.github.esimplified:android-sdk:5.0.0")` resolves to 5.0.0 and nothing else — there are no version ranges and no BOM anywhere in these instructions, so no release reaches your build until someone edits that line. Nothing below can arrive unannounced; this section tells you what to expect when you do choose to raise the number.

| What changed | Version goes | What you do |
|---|---|---|
| A fix | 2.1.0 → 2.1.1 | Nothing |
| Something added | 2.1.0 → 2.2.0 | Nothing |
| Something you call changed or went away | 2.1.0 → 3.0.0 | Update your code, then raise the version you depend on |

Those numbers are illustrative; 5.0.0 is the current release.

The convention maps straight onto our commit messages. A `fix:` commit is a patch, a `feat:` commit is a minor, and the major only moves for a change that breaks **callers** — a method you call renamed, removed, or given a new required parameter. Commits that break callers are marked with a `!`, as in `refactor(orders)!:`.

**One exception is worth knowing about.** A minor release can add a method to a repository interface. That never touches your calling code, but it does affect anyone who writes their own implementation of one of our interfaces, or a test fake — a new method means a missing override. Changes of that kind are always listed under **Breaking changes** at the top of the release notes, whatever the version number says, so nobody meets one by surprise.

Kotlin makes this far less painful here than on our iOS SDK. Interface methods can carry default parameter values, so when we add a parameter we give it a default and every existing implementation — yours included — keeps compiling untouched. Swift has no equivalent, which is why the iOS SDK runs into this and we largely do not.

CI enforces the rule rather than trusting it: a version bump that keeps the major while carrying commits marked breaking fails the build. How a version number becomes an artifact on Maven Central — what fires, what does not, and what to do when it half-fails — is under [Releasing](#releasing).

## Quick Start

### 1. Initialize the SDK

Call this once in your `Application.onCreate()`.

> ⚠️ **Do not ship `clientId`, `clientSecret`, or `awsWafToken` as string literals in your app code.** They're trivially extractable from a shipped APK. Fetch them at runtime from a server-controlled source — Firebase Remote Config is the recommended pattern, so you can rotate credentials without publishing a new app version.

```kotlin
// Fetch credentials from Firebase Remote Config at launch
val remoteConfig = Firebase.remoteConfig
remoteConfig.fetchAndActivate().await()

EsimplifiedSdk.initialize(
    context = this,
    config = SdkConfig(
        environment = SdkEnvironment.PRODUCTION,                    // or STAGING / TESTING
        clientName = "yourcompany",                                 // your registered brand name
        clientId = remoteConfig.getString("client_id"),             // OAuth2 client ID
        clientSecret = remoteConfig.getString("client_secret"),     // OAuth2 client secret
        awsWafToken = remoteConfig.getString("x_auth_validation"),  // AWS WAF validation token
        enableLogging = BuildConfig.DEBUG,                          // never enable in production
    )
)
```

The SDK constructs API URLs automatically from `clientName` and `environment`:
- **Staging:** `https://{clientName}.stage.esimplified.io`
- **Testing:** `https://{clientName}.test.esimplified.io`
- **Production:** `https://{clientName}.live.esimplified.io`

**About the testing environment:** functionally identical to staging, but token lifetimes are drastically shorter — access tokens expire after **120 seconds** (measured via `expires_in`), versus hours on staging/production. The SDK renews a token it issued once a fifth of its lifetime is left (never more than 5 minutes early), so a testing build renews about every 96 seconds, plus once on the first request after a cold start. Combined with the backend's single-use refresh-token rotation, this surfaces token-refresh and session-persistence bugs in seconds that would otherwise take a day of device idle time to reproduce. Use TESTING to verify auth flows (login, biometric re-login, cold-start refresh, logout); use STAGING for everything else.

If you can't use Remote Config, fetch from your own backend at launch. Avoid persisting these values long-term on device.

With the default storage, `initialize` throws `SecureStorageInitException` if the Android Keystore cannot be opened even after a wipe and one retry. See [Token Storage](#token-storage).

`EsimplifiedSdk.VERSION` holds the SDK version (`"5.0.0"`), for logs and bug reports.

### 2. Use the repositories

Every repository is a property on `EsimplifiedSdk`. No dependency injection is needed:

```kotlin
val esims = EsimplifiedSdk.esimRepository.getActiveEsims()
```

Take the interface as a constructor parameter, with the SDK property as the default, so tests can pass a fake:

```kotlin
class StoreViewModel(
    private val countryRepo: CountryRepository = EsimplifiedSdk.countryRepository,
    private val packagesRepo: PackagesRepository = EsimplifiedSdk.packagesRepository,
) : ViewModel() {

    fun loadPackages(countryCode: String) = viewModelScope.launch {
        val countries = countryRepo.getCountries()
        val packages = packagesRepo.getPackagesPage(
            Destination(code = countryCode)
        ).packages
    }
}
```

Reading a repository before `initialize` throws `IllegalStateException`.

### 3. Optional: Koin

With the `android-sdk-koin` add-on, load the SDK's module after `initialize`. `koinModule()` is an extension function, so it needs its own import:

```kotlin
import io.esimplified.sdk.EsimplifiedSdk
import io.esimplified.sdk.koinModule

startKoin {
    modules(
        EsimplifiedSdk.koinModule(),
        yourAppModule,
    )
}
```

The module provides the 18 repositories. Each lookup returns the same instance as the `EsimplifiedSdk` property at that moment, also after `initialize` is called again. It provides nothing else. Inject them by interface type as usual.

## Common Recipe — Buy an eSIM

End-to-end flow for purchasing an eSIM package:

```kotlin
// 1. Browse destinations
val countries = countryRepo.getCountries()

// 2. Show packages for selected country
val packages = packagesRepo.getPackagesPage(Destination(code = "US")).packages

// 3. Authenticate the customer
authRepo.login(email = email, password = password)

// 4. Create a Stripe payment intent
val payment = paymentsRepo.getPaymentIntent(
    PaymentRequest(
        type = "buy",
        iccid = null,
        customer = customerDetails,
        packageTypeId = packages.first().packageTypeId.toInt(),
        paymentMethod = "stripe_intent",
        autoTopUp = false,
        savePaymentMethod = true,
        loyaltyPointsAmount = null,
    )
)
// payment.transaction?.uri → Stripe client secret. Confirm via Stripe Android SDK.

// 5. Once Stripe confirms, fetch the order to get the eSIM QR code
val orderUuid = payment.transaction?.orderId ?: return
val order = ordersRepo.getOrderDetails(orderUuid = orderUuid)
// order.qrCode / order.qrCodeImageBase64 / order.activationCode

// 6. Confirm conversion tracking
ordersRepo.trackOrder(orderUuid = orderUuid)
```

Here `countryRepo` is `EsimplifiedSdk.countryRepository`, `packagesRepo` is `EsimplifiedSdk.packagesRepository`, and so on. `trackOrder` throws an `SdkError` if the call fails; the order is already paid by then, so log the failure rather than showing an error.

## SdkConfig

```kotlin
SdkConfig(
    environment: SdkEnvironment,                         // STAGING, TESTING or PRODUCTION
    clientName: String,                                  // your brand name (used to build API URL)
    apiVersion: String = "v2",                           // API version path segment
    clientId: String,                                    // OAuth2 client ID
    clientSecret: String,                                // OAuth2 client secret
    awsWafToken: String = "",                            // AWS WAF validation token
    enableLogging: Boolean = false,                      // enable OkHttp request/response logging
    customHeadersProvider: (() -> Map<String, String>)? = null, // optional extra headers per request
    enableCaching: Boolean = true,                       // in-memory response cache (see Caching)
    logger: SdkLogger? = null,                           // receive the SDK's own log lines (see Logging)
)
```

Setting `enableCaching = false` gives every cache entry a zero TTL, so every read goes to the network. Per-call `cacheTTL` arguments still apply when caching is on.

## Logging

The SDK has no logging dependency. It writes its own diagnostics to `android.util.Log` under the tag `EsimplifiedSdk`, and **only** when your app is debuggable or you set `enableLogging = true`. A release build of a release app logs nothing.

Log lines carry status codes, error classes and redacted request paths. They never carry an email address, a password, an access or refresh token, an ICCID, a customer id, an order UUID, a voucher code, or a raw request or response body. Path segments that look like an identifier are replaced with `…`, so a request reads `/api/v2/customer/esims/…/details/`.

To route the SDK's lines into your own logging, pass a `logger`. A supplied logger receives every line regardless of build type, so it is your choice where they end up:

```kotlin
SdkConfig(
    // …
    logger = { level, message, throwable ->
        when (level) {
            SdkLogLevel.ERROR -> Timber.e(throwable, message)
            SdkLogLevel.WARNING -> Timber.w(throwable, message)
            SdkLogLevel.DEBUG -> Timber.d(throwable, message)
        }
    },
)
```

`enableLogging = true` additionally turns on the SDK's OkHttp request/response logger, which redacts auth headers, sensitive body fields and sensitive values in the URL, and prints the rest of each URL and body. Keep it to debug builds.

Printing `RefreshedTokens`, `SdkConfig`, `Auth`, or a request or payment model that carries a password, token or key shows no secret, so one of them ending up in your own logs leaks nothing.

## SDK Structure

Where things live inside the SDK. You do not need this to integrate — everything you call is in `repository/`, `model/` and the three top-level files — but it helps when reading a stack trace. Anything marked internal is not on your compile classpath.

```
sdk/src/main/java/io/esimplified/sdk/
|-- EsimSdk.kt                            # EsimplifiedSdk entry point (initialize, repositories, VERSION, clearAllCaches)
|-- SdkConfig.kt                          # SdkConfig and the SdkEnvironment enum
|-- SdkLogger.kt                          # Logging seam: SdkLogger, SdkLogLevel, and the internal SdkLog
|-- auth/
|   |-- Auth.kt                           # Sealed interface: Unauthenticated | Authenticated
|   |-- SessionManager.kt                 # Session state interface
|   |-- SecureStorageProvider.kt          # Storage abstraction interface
|   |-- TokenRefresher.kt                 # Optional token renewal hook: TokenRefresher, RefreshedTokens
|   |-- DefaultSessionManager.kt          # internal — default session state
|   +-- DefaultSecureStorage.kt           # internal — Android Keystore storage, plus SecureStorageInitException
|-- network/
|   |-- SdkError.kt                       # Public error type (sealed, extends IOException) and ApiErrorCode
|   |-- ApiService.kt                     # internal — Retrofit endpoint definitions
|   |-- BaseResponse.kt                   # internal — paginated response wrapper
|   |-- ApiErrorMessage.kt                # internal — shared API error-body parser
|   |-- SdkCache.kt                       # internal — keyed in-memory cache
|   |-- SdkAuthInterceptor.kt             # internal — OkHttp auth and token refresh
|   +-- RedactingHttpLogger.kt            # internal — request/response logging with redaction
|-- model/                                # All API data models (see table below)
|-- repository/                           # Public repository interfaces
|   |-- AuthRepository.kt
|   |-- CountryRepository.kt
|   |-- EsimRepository.kt
|   |-- FaqAndSupportRepository.kt
|   |-- LocalizationRepository.kt
|   |-- LoyaltyRepository.kt
|   |-- MarketingRepository.kt
|   |-- NotificationRepository.kt
|   |-- OrdersRepository.kt
|   |-- PackagesRepository.kt
|   |-- PaymentsRepository.kt
|   |-- PhoneVerificationRepository.kt
|   |-- PromoCodeRepository.kt
|   |-- StoreReviewRepository.kt
|   |-- ThemeRepository.kt
|   |-- UserRepository.kt
|   |-- VisaRewardsRepository.kt
|   |-- VouchersRepository.kt
|   |-- RepositoryResult.kt               # value + isStale + failure wrapper
|   |-- CachedRead.kt                     # internal — the shared cached-read helper
|   +-- impl/                             # internal — repository implementations
+-- di/
    +-- SdkGraph.kt                       # internal — plain Kotlin wiring behind the EsimplifiedSdk properties

sdk-koin/src/main/java/io/esimplified/sdk/
+-- EsimplifiedSdkKoin.kt                 # Optional add-on: EsimplifiedSdk.koinModule()
```

## Money fields

Every money amount the API returns is exposed as a **`String`**, holding the server's decimal text verbatim (`"12.50"`). This matches the eSimplified iOS SDK field for field, and it means a price you render is exactly the price the server sent — no float rounding, no locale drift.

Each money field has a companion `…Value: Double?` accessor for arithmetic. Both are `null` when the API leaves the amount out; the SDK does not put a zero in its place:

```kotlin
plan.purchasePrice?.let { Text("${plan.currencyObject.symbol}$it") }   // display: use the String
val total = plan.purchasePriceValue?.let { it * quantity }             // arithmetic: use the …Value
```

| Model | String field | `Double` accessor |
|---|---|---|
| `PackagePlan` | `price: String?` | `priceValue: Double?` |
| `PackagePlan` | `discountedPrice: String?` | `discountedPriceValue: Double?` |
| `PackagePlan` | `purchasePrice: String?` (computed: `discountedPrice ?: price`) | `purchasePriceValue: Double?` |
| `OrderDetail` | `price: String?` (`purchase_price`) | `priceValue: Double?` |
| `OrderDetail` | `finalPrice: String?` | `finalPriceValue: Double?` |
| `OrderDetail` | `discountAmount: String?` | `discountAmountValue: Double?` |
| `Country` | `fromPrice: String?` | `fromPriceValue: Double?` |

Decoding accepts either a JSON string (`"12.50"`) or a bare number (`12.5`) for these fields, so a backend that changes its mind about quoting will not break the client.

`PackagePlan.convertedPrice` stays `Double?` — it is a `Double?` in the iOS SDK too. `OrderHistoryItem.finalPrice` / `purchasePrice` / `discountAmount` are `String?`; they have no `…Value` accessors, and neither does the iOS SDK's order-history model.

## All Models

Almost every model is a `@Serializable` data class in `io.esimplified.sdk.model`. The exceptions are noted in the table: `PackagesPage` is a plain data class the SDK assembles locally rather than decodes, and `RepositoryResult` / `SdkError` live in other packages.

Field-by-field tables for all of these are in [SDK_API_REFERENCE.md](SDK_API_REFERENCE.md#10-model-reference).

| Model | Description |
|---|---|
| `Customer` | Authenticated user profile (id, email, name, phone, wallet, referral code, acquisition source, notification flags) |
| `CustomerDetails` | Mutable customer fields for registration and profile updates |
| `CustomerForgetPassword` | Forgot password request (email) |
| `CustomerForgetPasswordResponse` | Forgot password API response |
| `CustomerChangePassword` | Change/reset password request payload |
| `Country` | Destination country (name, code, flag, slug, supported countries, `fromPrice`) |
| `CountryCode` | Phone number country code (dial code, pattern, emoji flag) |
| `SupportedCountry` | Minimal country reference (name + code) within a region/package |
| `Destination` | Query parameters for fetching packages (code, name, slug, region) |
| `PackagePlan` | eSIM data plan (name, price, data GB, validity, country, networks, discounts) |
| `PackagesPage` | A page of packages plus its total count and any active promo code |
| `PackageDetail` | Detailed package info with activation status and expiry |
| `CheckStockResponse` | Stock availability check result |
| `EsimInfo` | Basic eSIM metadata (ICCID, matching ID, SM-DP+ address) |
| `AssignedEsim` | Full eSIM assigned to a customer (ICCID, packages, balance, settings) |
| `EsimProfile` | eSIM profile state from the SM-DP+ platform |
| `EsimProfileState` | Enum: ENABLED, DOWNLOADED, INSTALLED, DISABLED, DELETED, RELEASED, ERROR |
| `OrderDetail` | Full order with pricing, eSIM profile, QR code, payment info, loyalty points |
| `OrdersPage` | A page of order history plus its total count and a `hasMore` flag |
| `OrderSettlement` | Sealed result of `awaitSettlement`: `Fulfilled(order)`, `Failed(order?)` or `Pending` |
| `OrderHistoryItem` | Summary order for history lists |
| `PurchaseCountry` | Country the purchase was made from (on `OrderHistoryItem`) |
| `OrderInfo` | Order info with customer details and QR code |
| `PaymentRequest` | Payment intent creation payload (package, customer, payment method, loyalty points, stored card, discount code, redirect URL) |
| `TransactionType` | Enum: BUY, TOP_UP. The `transactionType` of `payWithStoredPaymentMethod` and `startSmartPayPayment` |
| `SavedPaymentMethod` | A card the backend has on file (payment method id, brand, last four, expiry) |
| `PaymentMethodSetupIntent` | Stripe SetupIntent for saving a new card (client secret, customer id, publishable key) |
| `VerifyPaymentMethodRequest` | Card eligibility check payload (payment method id + discount code) |
| `DeletePaymentMethodResponse` | Confirmation that a saved card was removed (detail message) |
| `PaymentMethod` | Enum: STRIPE_INTENT, STRIPE_CHECKOUT, SMARTPAY, AGENT_PAYMENT, COMPLIMENTARY, VOUCHER, SPLIT_PAYMENT, PAY_WITH_POINTS, UNKNOWN (with `displayName` and `shouldShowAmount`) |
| `CurrencyObject` | Currency with symbol and ISO code |
| `QrCode` | QR code image (base64 + URL) |
| `NotificationSettings` | Notification preference (type + enabled flag) |
| `LoyaltyPointsDetail` | Loyalty points earned/spent on an order |
| `KredsQuoteRequest` | Request for Kreds-to-discount quote |
| `KredsQuoteResponse` | Quote result with pricing and points breakdown |
| `LoyaltyProvider` | Loyalty provider constants (`kreds`, `mokafaa`) |
| `MokafaaOtpPurpose` | Enum: ENROLLMENT, CHECKOUT. The `purpose` of `initiateMokafaaOtp` |
| `MokafaaOtpInitiateRequest` | Mokafaa OTP initiation payload (purpose + platform) |
| `MokafaaOtpInitiateResponse` | OTP session info (session ID, expiry, masked phone number) |
| `MokafaaOtpValidateRequest` | OTP validation payload (session ID, OTP, points, package type) |
| `MokafaaOtpValidateResponse` | OTP validation result (status, points redeemed) |
| `MokafaaEnrollment` | Mokafaa enrollment state on the customer profile |
| `MokafaaElection` | Mokafaa election flag returned on registration |
| `VisaRewardsIframeResponse` | Visa rewards verification iframe URL and token |
| `VisaRewardsResponse` | Visa rewards eligibility, status, and reward details |
| `VoucherRedeemRequest` | Voucher code redemption request |
| `VoucherRedeemResponse` | Voucher redemption result (success flag + redirect URL) |
| `GiftCardPreviewRequest` / `GiftCardPreviewResponse` / `GiftCardPackage` | Gift-card PIN preview: the request and the package the PIN unlocks |
| `GiftCardRedeemRequest` / `GiftCardRedeemResponse` | Gift-card redemption: the claim body and its 200 (redeemed, order) or 201 (awaiting email verification) result |
| `VerifyEmailRequest` | Email verification payload (email + link token or emailed code) |
| `PhoneOtpSendRequest` / `PhoneOtpSendResponse` | Phone verification: send a code by SMS or WhatsApp |
| `PhoneOtpVerifyRequest` / `PhoneOtpVerifyResponse` | Phone verification: verify the code |
| `DeleteProfileResponse` | Account deletion result |
| `GetTokenResponse` | OAuth token response returned by `login` and `signInWithGoogle` (access token, refresh token, expiry, customer, and `newUser` when the sign-in created the account) |
| `Localization` / `SupportedCurrency` / `SupportedLanguage` | The tenant's supported currencies and languages with their defaults |
| `LocalizationInclude` | Enum: CURRENCIES, LANGUAGES |
| `ProfileResponse` | Registration/profile-update response (customer fields) |
| `VerifyEmailResponse` | Email verification result (`isVerified`, and `newlyVerified` when the backend sends it) |
| `ChangePasswordResponse` | Password change/reset result |
| `PaymentResponse` | Payment intent response (URI, order ID, ephemeral key, publishable key) |
| `CheckoutCouponResponse` | Promo code application result (valid flag, discount, percentage) |
| `KredsLoyaltyBalanceResponse` | Loyalty balance (total points + detail) |
| `UserLocationResponse` | User's detected location (country, city, coordinates) |
| `RestrictedCountry` | Country with purchase restrictions |
| `RatingApiResponse` | Store review summary (verdict, counts, average rating, reviews, stats) |
| `Review` | A single store review (rating, title, comments, author, date) |
| `Author` | Review author (name, location) |
| `Stats` | Review statistics (company totals and per-star ratings) |
| `CompanyStats` | Company-level review count and average rating |
| `Ratings` | Per-star review counts |
| `Faq` | A single destination FAQ (question + answer) |
| `DestinationFaqResponse` | FAQ list for a destination (slug, name, language, faqs) |
| `ThemePage` | Theme for a page (url path, featured image, accent colour) |
| `ThemeDestination` | Theme for a destination (image, gallery, country code) |
| `ThemeImage` | Theme image (url + accent colour) |
| `ApiErrorResponse` | Standardized API error (detail, error, message) |
| `IframeRequest` | Iframe vendor request |
| `RepositoryResult<T>` | Read result: `value`, `isStale`, `failure` (in `io.esimplified.sdk.repository`) |
| `SdkError` | Sealed error type every repository failure is reported as: thrown by plain calls, returned in `RepositoryResult.failure` (in `io.esimplified.sdk.network`) |
| `ProfileReusePolicy` | eSIM profile reuse policy |
| `RestrictedFor` | A country a restriction applies to (code + name) |
| `RestrictionType` | Enum: GLOBAL, LOCAL |
| `LoyaltyPointsOriginal` | Pre-conversion USD amount behind a `LoyaltyPointsDetail` |
| `KredsQuotePricing` | Price breakdown on a quote, per currency |
| `KredsQuoteOrderCurrency` | Quote breakdown in the order's own currency |
| `KredsQuoteUsdPricing` | Quote breakdown in USD |
| `KredsQuotePreferredPricing` | Quote total in the customer's preferred currency |
| `KredsQuotePoints` | Points requested vs actually applied, with per-currency values |
| `KredsQuoteValue` | An amount plus its currency, inside a points breakdown |
| `QuoteNotice` | Server-side warning attached to a quote (code + message) |
| `CheckoutCouponRequest` | Promo code request payload (built internally) |
| `UpdateCustomerPreferencesRequest` | Language/currency preferences payload (built internally) |
| `GetTokenIntrospectResponse` | OAuth token introspection result (not reached by any repository method) |
| `SecureStorageInitException` | Thrown by `initialize()` when the Keystore storage cannot start (in `io.esimplified.sdk.auth`) |

## Caching and offline reads

Every list and detail read is served through an in-process cache keyed by call and arguments. Two optional arguments appear on those methods:

- **`forceRefresh: Boolean = false`** — skip the cache and go to the network. (`LoyaltyRepository.getLoyaltyBalance` defaults to `true`; a points balance is never served from cache unless you ask for it.)
- **`cacheTTL: Duration`** — how long this read stays fresh. Each repository exposes its own default as a constant, e.g. `EsimRepository.ESIM_LIST_TTL`.

Each cached method comes in two forms. The plain read returns the newest data, or the cached copy if the refresh fails, and throws an `SdkError` only when there is no data at all. The `…Result` twin never throws: it returns the value, whether it is stale, and the failure:

```kotlin
data class RepositoryResult<T>(
    val value: T,
    val isStale: Boolean = false,   // value came from an expired cache entry
    val failure: SdkError? = null,  // what the refresh failed with, if it did
) {
    val didFail: Boolean
    val isOffline: Boolean          // failure is SdkError.NoInternetConnection
}
```

That lets a screen show last-known data with an "offline" banner rather than an error page:

```kotlin
val result = esimRepo.getEsimsResult()
render(result.value)
if (result.isStale && result.isOffline) showOfflineBanner()
```

A plain read only ever throws an `SdkError`; any other failure is wrapped in `SdkError.Unknown`. A plain list read with no cached copy throws when the refresh fails; an empty list the server actually sent is returned as it is, and a cached empty list is returned when the refresh fails, like any other cached copy.

Every `…Result` twin never throws, including the default bodies on the repository interfaces: a fake that only implements the plain read gets a twin that reports the failure as an `SdkError` with an empty or `null` value.

In 5.0.0 these plain reads throw when there is no data, where 4.x returned `null` or an empty value: `fetchTerms`, `fetchPrivacy`, `fetchFaqs`, `fetchLocalization`, `fetchPromos`, `fetchDestinationFaqs` and `getPackagesPage`. Their `…Result` twins still never throw.

`SdkError` (in `io.esimplified.sdk.network`) is a sealed subclass of `IOException`:

| Case | Meaning |
|---|---|
| `ApiError(statusCode, message, apiCode)` | Server responded with an error status. `message` is the backend's own text, ready to show; `apiCode` is the body's `code`, checked with `hasApiCode(ApiErrorCode.…)` |
| `AuthenticationRequired` | No valid session |
| `NoInternetConnection` | Host unreachable / connection refused |
| `DecodingError(cause)` | Response did not match the model. `message` is deliberately generic; `cause` carries the detail |
| `InvalidURL(url)` | Malformed URL |
| `Unknown(cause)` | Anything else |

Every API rejection a repository raises is an `ApiError`, and its `message` is safe to put in front of a
customer — it is the text the backend sent, with no status code or class name wrapped around it. When the
answer is an HTML page (from a gateway or a firewall, not the backend), `message` is the HTTP status text
or the SDK's own fallback text, never the page. Every other
case means the SDK itself failed, and its message is for your logs. That is the whole test a screen needs:

```kotlin
val text = when (error) {
    is SdkError.ApiError -> error.message
    else -> getString(R.string.generic_error)
}
```

Cache control:

- `EsimplifiedSdk.clearAllCaches()` — drop everything. `logout()` already does this for you; call it directly only when you want a clean slate without ending the session.
- The cache belongs to one customer. The SDK empties it whenever `sessionManager.getAuthState()` reports a different customer id than the one the entries were stored for, or no customer at all: after `logout()`, a successful `deleteProfile()`, a rejected token renewal, a `TokenRefresher` that refuses the session, a sign-in as someone else, or your own `SessionManager` changing its state.
- `repository.invalidateCache()` — drop just that repository's entries.

## All Repository Methods

Every repository is a property on `EsimplifiedSdk`, for example `EsimplifiedSdk.authRepository`. With the Koin add-on they are also available from Koin, injected by interface type.

Where a signature below shows `forceRefresh` / `cacheTTL`, see [Caching and offline reads](#caching-and-offline-reads). Every such method also has a `…Result` twin returning `RepositoryResult<…>`; they are listed once per repository rather than repeated per method.

### AuthRepository

`EsimplifiedSdk.authRepository`. Authentication, registration, password management, email verification, account deletion and session control.

| Method | Signature | Description |
|---|---|---|
| `login` | `suspend fun login(email: String, password: String): GetTokenResponse` | Authenticate with email/password and save the session. `user` is always set on the returned response |
| `loginWithRefreshToken` | `suspend fun loginWithRefreshToken(refreshToken: String): Customer` | Re-authenticate using a stored refresh token. A rejected token (HTTP 400, 401 or 403) clears the session and throws `SdkError.AuthenticationRequired`. Any other failure, such as a 500 or no connection, keeps the session and throws the matching `SdkError` |
| `signInWithGoogle` | `suspend fun signInWithGoogle(email, firstName, lastName, fullName, phoneNumber, providerAccountId, idToken): GetTokenResponse` | Authenticate via Google Sign-In and save the session. `user` is always set; `newUser` is `true` when this sign-in created the account |
| `register` | `suspend fun register(email, password, firstName, lastName, phoneNumber, marketingConsent, referredBy?, loyaltyElection?): ProfileResponse` | Create a new customer account (optionally electing a loyalty provider) |
| `forgotPassword` | `suspend fun forgotPassword(email: String): CustomerForgetPasswordResponse` | Request a password reset email |
| `changePassword` | `suspend fun changePassword(currentPassword: String, newPassword: String): ChangePasswordResponse` | Change password for authenticated user |
| `resetPassword` | `suspend fun resetPassword(email: String, token: String, newPassword: String): ChangePasswordResponse` | Reset password using email token |
| `verifyEmail` | `suspend fun verifyEmail(email: String, token: String? = null, orderUUID: String? = null, code: String? = null): VerifyEmailResponse` | Verify an email address with the link token or the emailed 6-digit code. The response carries `newlyVerified` when the backend sends it |
| `deleteProfile` | `suspend fun deleteProfile(): DeleteProfileResponse` | Delete the authenticated user's account. On success the SDK empties its cache; call `logout()` to end the session |
| `logout` | `suspend fun logout()` | Clear stored session, tokens and every cached read |

Profile reads and updates are on [UserRepository](#userrepository).

### UserRepository

`EsimplifiedSdk.userRepository`. The signed-in customer's profile, preferences and location.

| Method | Signature | Description |
|---|---|---|
| `fetchProfile` | `suspend fun fetchProfile(): Customer` | `GET api/v2/customer/` — the customer of record. Throws `SdkError.AuthenticationRequired` when no customer is signed in, otherwise fetches the full profile, merges in the loyalty provider and enrolment from `customer/preferences/`, and saves it to the session |
| `updateProfile` | `suspend fun updateProfile(firstName: String? = null, lastName: String? = null, phoneNumber: String? = null, email: String? = null, password: String? = null): ProfileResponse` | Partial profile update — every field optional, only the given fields are sent — then re-fetch the full customer. `email` is sent as `new_email`, and only when it differs from the stored email |
| `updatePreferences` | `suspend fun updatePreferences(preferredLanguage: String?, preferredCurrency: String?): Customer` | Update language/currency preferences, then re-fetch the full customer |
| `getUserLocation` | `suspend fun getUserLocation(): UserLocationResponse` | Detect the customer's current country via IP (never cached) |

**On the re-fetch:** `updateProfile` and `updatePreferences` call `fetchProfile()` after a successful write, so the `Customer` you hold afterwards is the server's, not a locally patched copy. If that re-fetch fails the SDK patches the session's customer with the fields you just sent instead, so an update never fails because the follow-up read did.

### CountryRepository

`EsimplifiedSdk.countryRepository`. Destination country browsing and search.

| Method | Signature | Description |
|---|---|---|
| `getCountries` | `suspend fun getCountries(forceRefresh: Boolean = false, cacheTTL: Duration = COUNTRIES_TTL): List<Country>` | Fetch all supported destination countries |
| `getPopularCountries` | `suspend fun getPopularCountries(forceRefresh: Boolean = false, cacheTTL: Duration = COUNTRIES_TTL): List<Country>` | The tenant's popular destinations, in the server's order |
| `search` | `suspend fun search(query: String): List<Country>` | Search countries by name (never cached) |
| `invalidateCache` | `suspend fun invalidateCache()` | Drop this repository's cache entries |

`…Result` twins: `getCountriesResult`, `getPopularCountriesResult`. Default TTL: `COUNTRIES_TTL` = 24 h.

### PackagesRepository

`EsimplifiedSdk.packagesRepository`. eSIM data package browsing and stock checks.

| Method | Signature | Description |
|---|---|---|
| `getPackagesPage` | `suspend fun getPackagesPage(destination: Destination, forceRefresh: Boolean = false, cacheTTL: Duration = PACKAGES_TTL, promoCode: String? = null): PackagesPage` | Fetch packages for a destination, with the total count and any promo code the API attached to the page. Read `.packages` for the list. `promoCode` asks for the prices under that code |
| `getTopUpPackages` | `suspend fun getTopUpPackages(iccid: String, forceRefresh: Boolean = false, cacheTTL: Duration = PACKAGES_TTL): List<PackagePlan>` | Fetch top-up packages for an existing eSIM |
| `checkStock` | `suspend fun checkStock(packageTypeId: Int, forceRefresh: Boolean = false, cacheTTL: Duration = PACKAGES_TTL): CheckStockResponse` | Check if a specific package is in stock |
| `invalidateCache` | `suspend fun invalidateCache()` | Drop this repository's cache entries |

`…Result` twins: `getPackagesPageResult`, `getTopUpPackagesResult`, `checkStockResult`. Default TTL: `PACKAGES_TTL` = 1 h. A read with a `promoCode` is cached under its own key, so it never answers, or is answered by, the plain read.

```kotlin
val plans = EsimplifiedSdk.packagesRepository.getPackagesPage(Destination(code = "FR")).packages
```

> `getPackageRating()` moved to [`StoreReviewRepository.fetchStoreReview()`](#storereviewrepository) in 2.0.

### EsimRepository

`EsimplifiedSdk.esimRepository`. eSIM lifecycle management for authenticated users.

| Method | Signature | Description |
|---|---|---|
| `getEsims` | `suspend fun getEsims(showLegacy: Boolean? = null, isPrimary: Boolean? = null, forceRefresh: Boolean = false, cacheTTL: Duration = ESIM_LIST_TTL, includeBase64QrCode: Boolean = false): List<AssignedEsim>` | Fetch all eSIMs assigned to the customer |
| `getActiveEsims` | same parameters as `getEsims` | Fetch only non-archived eSIMs |
| `getArchivedEsims` | same parameters as `getEsims` | Fetch only archived eSIMs |
| `getEsimByIccid` | `suspend fun getEsimByIccid(iccid: String, forceRefresh: Boolean = false, cacheTTL: Duration = ESIM_DETAILS_TTL, includeBase64QrCode: Boolean = false): AssignedEsim` | Fetch a single eSIM from `customer/esims/{iccid}/details/` |
| `updateEsim` | `suspend fun updateEsim(iccid: String, name: String? = null, isAutoTopUp: Boolean? = null, isArchived: Boolean? = null, isPrimary: Boolean? = null)` | Update eSIM settings. Only the given fields are sent, as JSON, so a rename never resets the primary flag. Set the primary eSIM with `updateEsim(iccid, isPrimary = true)`. Throws if the server rejects the write |
| `invalidateCache` | `suspend fun invalidateCache()` | Drop both the list and detail cache entries |

`…Result` twins: `getEsimsResult`, `getActiveEsimsResult`, `getArchivedEsimsResult`, `getEsimByIccidResult`. Default TTLs: `ESIM_LIST_TTL` = 24 h, `ESIM_DETAILS_TTL` = 5 min.

**`showLegacy` has three cases, not two.** `null` is not the same as `false`, which is why the parameter is `Boolean?` on every list read:

| You pass | The request carries | The API returns |
|---|---|---|
| left out, or `null` | no `show_legacy` parameter at all | all **universal** eSIMs, for tenants that `use_universal` |
| set to `false` | `show_legacy=false` | just universal eSIMs |
| set to `true` | `show_legacy=true` | **all** eSIMs, universal and legacy |

Leaving the parameter out lets the API decide by tenant; `false` states the choice; `true` widens the list. The three are cached separately, so a list fetched under one never satisfies a read asking for another. This matches the iOS SDK, where `showLegacy` is `Bool?` and defaults to `nil`.

**`includeBase64QrCode`** asks the API to embed the QR code image with the eSIM, so an install screen needs one request rather than two. When it is set, `AssignedEsim.qrCodeImageBase64` is populated alongside `smDpAddress` and `activationCode`, and `AssignedEsim.canInstallDirectly` reports whether the eSIM carries enough to hand straight to the Android eSIM installer — no order lookup required:

```kotlin
val esim = esimRepo.getEsimByIccid(iccid, includeBase64QrCode = true)
if (esim.canInstallDirectly) {
    val activation = listOf("LPA:1", esim.smDpAddress, esim.activationCode).joinToString("$")
    install(activation)
}
```

Lists are requested newest-first (`order_by=-assigned_date`) and capped at 1000 entries, matching the iOS SDK.

### OrdersRepository

`EsimplifiedSdk.ordersRepository`. Order history, order details, invoices, and conversion tracking.

| Method | Signature | Description |
|---|---|---|
| `getOrderHistory` | `suspend fun getOrderHistory(withLoyaltyPoints: Boolean = false, forceRefresh: Boolean = false, cacheTTL: Duration = ORDERS_LIST_TTL): List<OrderHistoryItem>` | Fetch past orders; `withLoyaltyPoints = true` also asks for the points earned and spent on each |
| `getOrderDetails` | `suspend fun getOrderDetails(orderUuid: String, forceRefresh: Boolean = false, cacheTTL: Duration = ORDER_DETAIL_TTL): OrderDetail` | Fetch full order details including eSIM profile and QR code |
| `getOrdersPage` | `suspend fun getOrdersPage(limit: Int = ORDERS_PAGE_LIMIT, offset: Int = 0, withLoyaltyPoints: Boolean = false, forceRefresh: Boolean = false, cacheTTL: Duration = ORDERS_LIST_TTL): OrdersPage` | Paged order read, with the total count and a `hasMore` flag |
| `getOrderInvoice` | `suspend fun getOrderInvoice(orderUuid: String): ByteArray` | Download the order's PDF invoice bytes |
| `awaitSettlement` | `suspend fun awaitSettlement(orderUuid: String, interval: Duration = SETTLEMENT_INTERVAL, timeout: Duration = SETTLEMENT_TIMEOUT): OrderSettlement` | Poll until the order is fulfilled, has failed, or the wait runs out; for a redirect checkout such as SmartPay |
| `trackOrder` | `suspend fun trackOrder(orderUuid: String)` | Mark an order's conversion as tracked. Throws an `SdkError` when the call fails |
| `invalidateCache` | `suspend fun invalidateCache()` | Drop this repository's cache entries |

`…Result` twins: `getOrderHistoryResult`, `getOrderDetailsResult`, `getOrdersPageResult`. Default TTLs: `ORDERS_LIST_TTL` = 10 min, `ORDER_DETAIL_TTL` = 5 min.

**Pending orders:** `getOrderDetails` retries an order whose `orderStatus` is still `pending` up to 5 times, one second apart, before returning it. A checkout screen can call it straight after Stripe confirms without polling itself.

### PaymentsRepository

`EsimplifiedSdk.paymentsRepository`. Payment intent creation for Stripe/Google Pay checkout, the customer's saved cards, and SmartPay hosted checkout.

| Method | Signature | Description |
|---|---|---|
| `getPaymentIntent` | `suspend fun getPaymentIntent(request: PaymentRequest): PaymentResponse` | Create a payment intent for checkout |
| `getPaymentMethods` | `suspend fun getPaymentMethods(discountCode: String? = null): List<SavedPaymentMethod>` | The customer's saved cards; with `discountCode`, only the cards eligible for that code |
| `deletePaymentMethod` | `suspend fun deletePaymentMethod(paymentMethodId: String): DeletePaymentMethodResponse` | Remove a saved card; returns the backend's confirmation message (an empty `204` gives one with no message). Any other status throws `SdkError.ApiError` with that status and the backend's message |
| `createPaymentMethodSetupIntent` | `suspend fun createPaymentMethodSetupIntent(): PaymentMethodSetupIntent` | A Stripe SetupIntent for saving a new card without charging it |
| `verifyPaymentMethod` | `suspend fun verifyPaymentMethod(paymentMethodId: String, discountCode: String): SavedPaymentMethod` | Check a saved card against a discount code; `400` when the card is not eligible, `404` when it is not the customer's |
| `payWithStoredPaymentMethod` | `suspend fun payWithStoredPaymentMethod(paymentMethodId: String, transactionType: TransactionType, packageTypeId: Int, iccid: String? = null, discountCode: String? = null): PaymentResponse` | Charge a saved card with no Stripe sheet, optionally under a discount code |
| `startSmartPayPayment` | `suspend fun startSmartPayPayment(transactionType: TransactionType, packageTypeId: Int, iccid: String? = null, loyaltyPointsAmount: Double? = null, redirectUrl: String): PaymentResponse` | Start a SmartPay (Bank Muscat) hosted checkout; open `transaction.uri` in a browser |

`transactionType` is `TransactionType.BUY` or `TransactionType.TOP_UP` (in `io.esimplified.sdk.model`). Send `iccid` only with `TOP_UP`.

A rejected payment throws `SdkError.ApiError`. When the error body carries a payment `type`, such as `"VALIDATION_ERROR"`, it is the error's `apiCode`.

### PromoCodeRepository

`EsimplifiedSdk.promoCodeRepository`. Promotional code management.

| Method | Signature | Description |
|---|---|---|
| `addPromoCode` | `suspend fun addPromoCode(code: String): CheckoutCouponResponse` | Apply a promo code to the customer's account |
| `getPromoCode` | `suspend fun getPromoCode(): CheckoutCouponResponse` | Retrieve the currently applied promo code |
| `removePromoCode` | `suspend fun removePromoCode(): CheckoutCouponResponse` | Remove the applied promo code |

### LoyaltyRepository

`EsimplifiedSdk.loyaltyRepository`. Loyalty program balance, quotes, and Mokafaa OTP flows (enrollment and checkout burn).

| Method | Signature | Description |
|---|---|---|
| `getLoyaltyBalance` | `suspend fun getLoyaltyBalance(forceRefresh: Boolean = true, cacheTTL: Duration = KREDS_BALANCE_TTL): KredsLoyaltyBalanceResponse` | Fetch the customer's current loyalty balance. Note `forceRefresh` defaults to `true`. Throws if there is no value to return |
| `getLoyaltyBalanceResult` | `suspend fun getLoyaltyBalanceResult(forceRefresh: Boolean = true, cacheTTL: Duration = KREDS_BALANCE_TTL): RepositoryResult<KredsLoyaltyBalanceResponse?>` | The same read, reported rather than thrown — falls back to the expired cache entry with `isStale = true` and the failure attached |
| `getKredsQuote` | `suspend fun getKredsQuote(packageTypeId: Int, loyaltyPointsAmount: Double): KredsQuoteResponse` | Get a discount quote for applying Kreds to a package |
| `getMokafaaQuote` | `suspend fun getMokafaaQuote(packageTypeId: Int, loyaltyPointsToUse: Int): KredsQuoteResponse` | Get a discount quote for applying Mokafaa points to a package |
| `initiateMokafaaOtp` | `suspend fun initiateMokafaaOtp(purpose: MokafaaOtpPurpose, platform: String = MokafaaOtpInitiateRequest.Platform.ANDROID): MokafaaOtpInitiateResponse` | Start a Mokafaa OTP session. `purpose` is `MokafaaOtpPurpose.ENROLLMENT` or `MokafaaOtpPurpose.CHECKOUT` |
| `validateMokafaaOtp` | `suspend fun validateMokafaaOtp(sessionId: String, otp: String, points: Int? = null, packageTypeId: Int? = null): MokafaaOtpValidateResponse` | Validate the SMS OTP; `points` is required for checkout, omitted for enrollment |
| `invalidateCache` | `suspend fun invalidateCache()` | Drop this repository's cache entries |

Default TTL: `KREDS_BALANCE_TTL` = 1 h. `getLoyaltyBalanceResult` is the underlying call and `getLoyaltyBalance` unwraps it, so the two never disagree about what was fetched — only about how a failure reaches you. `value` is nullable because it is `null` when nothing was ever cached and the refresh failed; that is the case in which `getLoyaltyBalance` throws.

Mokafaa methods throw `SdkError.ApiError` on HTTP errors — `message` is the backend error verbatim, `statusCode` lets callers branch on 400/401/503.

### LocalizationRepository

`EsimplifiedSdk.localizationRepository`. The currencies and languages the tenant supports, served by the API.

| Method | Signature | Description |
|---|---|---|
| `fetchLocalization` | `suspend fun fetchLocalization(include: LocalizationInclude? = null, forceRefresh: Boolean = false, cacheTTL: Duration = LOCALIZATION_TTL): Localization` | Supported currencies and languages. Pass `include` to fetch one list only. Throws an `SdkError` when nothing is cached and the request fails |
| `invalidateCache` | `suspend fun invalidateCache()` | Drop this repository's cache entries |

`…Result` twin: `fetchLocalizationResult`, which returns an empty `Localization` with the failure instead. Default TTL: `LOCALIZATION_TTL` = 1 h.

### ThemeRepository

`EsimplifiedSdk.themeRepository`. Brand theming served by the API, so imagery and accent colours change without an app release.

| Method | Signature | Description |
|---|---|---|
| `fetchPageTheme` | `suspend fun fetchPageTheme(page: String, forceRefresh: Boolean = false, cacheTTL: Duration = THEME_TTL): ThemePage?` | Theme for a named page. `null` when the API has no theme for it |
| `fetchDestinationTheme` | `suspend fun fetchDestinationTheme(countryCode: String, forceRefresh: Boolean = false, cacheTTL: Duration = THEME_TTL): ThemeDestination?` | Theme for a destination, matched case-insensitively on country code |
| `invalidateCache` | `suspend fun invalidateCache()` | Drop this repository's cache entries |

`…Result` twins: `fetchPageThemeResult`, `fetchDestinationThemeResult`. Default TTL: `THEME_TTL` = 1 h.

### FaqAndSupportRepository

`EsimplifiedSdk.faqAndSupportRepository`. Destination FAQ content, and the three long-form content documents: terms, privacy and general FAQs.

| Method | Signature | Description |
|---|---|---|
| `fetchDestinationFaqs` | `suspend fun fetchDestinationFaqs(countryNameSlug: String, forceRefresh: Boolean = false, cacheTTL: Duration = FAQS_TTL): List<Faq>` | FAQs for a destination slug |
| `fetchTerms` | `suspend fun fetchTerms(language: String, forceRefresh: Boolean = false, cacheTTL: Duration = FAQS_TTL): ContentDocument` | Terms of service as a structured document |
| `fetchPrivacy` | `suspend fun fetchPrivacy(language: String, forceRefresh: Boolean = false, cacheTTL: Duration = FAQS_TTL): ContentDocument` | Privacy policy as a structured document |
| `fetchFaqs` | `suspend fun fetchFaqs(language: String, forceRefresh: Boolean = false, cacheTTL: Duration = FAQS_TTL): ContentDocument` | General FAQs as a structured document |
| `invalidateCache` | `suspend fun invalidateCache()` | Drop this repository's cache entries |

`…Result` twins: `fetchDestinationFaqsResult`, `fetchTermsResult`, `fetchPrivacyResult`, `fetchFaqsResult`. Default TTL: `FAQS_TTL` = 24 h. With nothing cached and a failed request, the plain reads throw an `SdkError`; the `…Result` twins return `null` (or an empty list) with the failure.

A `ContentDocument` is a tree: `blocks` are the renderable pieces at one level, `children` are the
sections below it. Render a block with an exhaustive `when` and let `ContentBlock.Unknown` fall
through — that case is what lets a document written for a newer SDK still display here.

```kotlin
val terms = EsimplifiedSdk.faqAndSupportRepository.fetchTerms(language = "en")
terms.children.forEach { section ->
    section.blocks.forEach { block ->
        when (block) {
            is ContentBlock.Heading -> renderHeading(block.text)
            is ContentBlock.Paragraph -> renderParagraph(block.text)
            is ContentBlock.ListBlock -> renderList(block.list)
            ContentBlock.Unknown -> Unit
        }
    }
}
```

`language` never reaches the server. The document comes back in whatever language the
`accept-language` header asks for — `Customer.preferredLanguage` once signed in, or your
`customHeadersProvider` before that. The argument exists so a document cached in one language is not
served after the customer switches to another.

### MarketingRepository

`EsimplifiedSdk.marketingRepository`. Marketing promos for the carousel.

| Method | Signature | Description |
|---|---|---|
| `fetchPromos` | `suspend fun fetchPromos(language: String, forceRefresh: Boolean = false, cacheTTL: Duration = MARKETING_TTL): List<Promo>` | Marketing promos in display order. Throws an `SdkError` when nothing is cached and the request fails |
| `invalidateCache` | `suspend fun invalidateCache()` | Drop this repository's cache entries |

`…Result` twin: `fetchPromosResult`. Default TTL: `MARKETING_TTL` = 1 h. As with the content documents, `language` only keys the cache.

### StoreReviewRepository

`EsimplifiedSdk.storeReviewRepository`. App store review summary, used to drive rating prompts and social proof.

| Method | Signature | Description |
|---|---|---|
| `fetchStoreReview` | `suspend fun fetchStoreReview(forceRefresh: Boolean = false, cacheTTL: Duration = STORE_REVIEW_TTL): RatingApiResponse` | Store review summary, reviews, and stats |
| `invalidateCache` | `suspend fun invalidateCache()` | Drop this repository's cache entries |

`…Result` twin: `fetchStoreReviewResult`. Default TTL: `STORE_REVIEW_TTL` = 24 h.

### NotificationRepository

`EsimplifiedSdk.notificationRepository`. Push notification settings management.

| Method | Signature | Description |
|---|---|---|
| `getSettings` | `suspend fun getSettings(): List<NotificationSettings>` | Fetch notification preferences |
| `updateSettings` | `suspend fun updateSettings(settings: List<NotificationSettings>)` | Update notification preferences |

### VisaRewardsRepository

`EsimplifiedSdk.visaRewardsRepository`. Visa rewards verification and activation flow.

| Method | Signature | Description |
|---|---|---|
| `getIframe` | `suspend fun getIframe(isEU: Boolean): VisaRewardsIframeResponse` | Get the Visa verification iframe URL |
| `verify` | `suspend fun verify(token: String): VisaRewardsResponse` | Verify a Visa reward token |
| `activate` | `suspend fun activate(token: String, rewardCode: String, iccid: String? = null): VisaRewardsResponse` | Redeem a verified Visa reward; `iccid` puts a global eSIM reward onto an existing eSIM |

### PhoneVerificationRepository

`EsimplifiedSdk.phoneVerificationRepository`. Phone number verification with a 6-digit code.

| Method | Signature | Description |
|---|---|---|
| `sendCode` | `suspend fun sendCode(phoneNumber: String, channel: PhoneOtpChannel): PhoneOtpSendResponse` | Send the code by `SMS` or `WHATSAPP` |
| `verifyCode` | `suspend fun verifyCode(code: String): PhoneOtpVerifyResponse` | Verify the code, then re-fetch the customer for a fresh `phoneVerified` |

### VouchersRepository

`EsimplifiedSdk.vouchersRepository`. Voucher code and InComm gift-card redemption. Each method returns the response and throws an `SdkError` on failure.

| Method | Signature | Description |
|---|---|---|
| `redeemVoucher` | `suspend fun redeemVoucher(code: String): VoucherRedeemResponse` | Redeem a voucher code |
| `previewGiftCard` | `suspend fun previewGiftCard(pin: String): GiftCardPreviewResponse` | Show the package a gift-card PIN unlocks, without spending the card |
| `redeemGiftCard` | `suspend fun redeemGiftCard(request: GiftCardRedeemRequest): GiftCardRedeemResponse` | Redeem a gift-card PIN; 200 for a verified customer, 201 when the email still needs verifying |

## Errors and exceptions

Every failed read, and every API rejection, is an `SdkError`. A `…Result` read reports its failure in `RepositoryResult.failure` and does not throw. Every other call throws. The cases are listed under [Caching and offline reads](#caching-and-offline-reads).

| Failure | Thrown by | Meaning |
|---|---|---|
| `SdkError.ApiError(statusCode, message, apiCode)` | Any call the server rejects | `message` is the backend's text, ready to show. `apiCode` is the body's `code`; for a rejected payment it is the payment `type`, such as `"VALIDATION_ERROR"` |
| `SdkError.AuthenticationRequired` | `AuthRepository.loginWithRefreshToken` when the token is rejected, and any authenticated call whose token renewal is rejected or whose `TokenRefresher` refuses the session | The session has already been cleared — send the user to sign-in |
| `SdkError.NoInternetConnection`, `DecodingError`, `InvalidURL`, `Unknown` | Any call | The SDK itself failed. Log the message; do not show it |
| `SecureStorageInitException` | `EsimplifiedSdk.initialize()`, with the default storage | The Android Keystore could not be opened, even after a wipe and one retry. The SDK refuses to fall back to plaintext and is not initialized — call `initialize` again with your own `storageProvider` |

What each 4.x exception became is in [MIGRATION.md](MIGRATION.md).

## Authentication Flow

The SDK handles the complete authentication lifecycle internally.

### Login

```
App calls AuthRepository.login(email, password)
  -> SDK sends POST /auth/token/ (grant_type=password)
  -> API returns access_token, refresh_token, expires_in
  -> SDK saves tokens + user profile through the SessionManager (Keystore storage by default)
  -> SDK updates SessionManager state to Auth.Authenticated
  -> Returns the GetTokenResponse to the app
```

### Token Storage

By default, tokens and user data are stored by the internal `DefaultSecureStorage`, backed by the Android Keystore. Values are encrypted with AES-256-GCM and key names are hashed with HMAC-SHA256, both with keys held in the Keystore.

If the Keystore cannot be opened, the SDK wipes its storage and tries once more. If that also fails, it **throws `SecureStorageInitException` and does not fall back to plaintext `SharedPreferences`** — auth tokens would otherwise be written unencrypted to the device. The SDK is then **not initialized**: there is no session to sign out of, and every `EsimplifiedSdk` property throws `IllegalStateException`. Catch the exception where you call `EsimplifiedSdk.initialize()` and call `initialize` again with your own `storageProvider` (see [Custom Storage](#custom-storage)). The stored session is gone, so the customer signs in again.

```kotlin
try {
    EsimplifiedSdk.initialize(context = this, config = config)
} catch (e: SecureStorageInitException) {
    EsimplifiedSdk.initialize(context = this, config = config, storageProvider = MyStorage())
}
```

A value the Keystore can no longer authenticate is removed and read as missing. A Keystore that fails for another reason leaves the stored value in place and the read returns its default, so a passing fault does not sign the customer out for good. If that happens while the default `SessionManager` restores the session at start-up, the customer is signed out for that launch only: nothing stored is changed, and the next launch reads the session again. The default `SessionManager` writes a session's values together: if one of them cannot be encrypted, none is written and the previously stored session stays complete.

**5.0.0 signs users out once.** Up to 4.x the default storage was AndroidX `EncryptedSharedPreferences`. 5.0.0 deletes that file on start and carries nothing over, so an app that relies on the default storage asks its customer to sign in again after the update. Apps that pass their own `storageProvider` are not affected.

### Automatic Token Refresh

The SDK's internal OkHttp interceptor handles token refresh transparently:

1. Every authenticated API request includes a `Bearer` token. A token within five minutes of expiry is renewed before the request goes out. For a token the SDK issued through a renewal, the window is a fifth of its lifetime when that is shorter (24 seconds for a 120-second token), so a short-lived token is not renewed before every request
2. If the API returns `401 Unauthorized`, the interceptor automatically:
   - Sends a refresh token request to `POST /auth/token/` (grant_type=refresh_token), or calls your `TokenRefresher` if you passed one
   - Updates the stored tokens via `SessionManager.save()`
   - Retries the original request with the new access token
3. If the refresh **is rejected** — HTTP 400, 401 or 403, or there is no refresh token to send — the session ends, the user is signed out, and the call throws `SdkError.AuthenticationRequired`
4. If the refresh fails for any other reason — a 500, a gateway error, a dropped connection — the session is **kept** and the failure is surfaced to the caller (a server failure as an `SdkError.ApiError`)
5. A `403` whose body carries a `code` (for example `phone_verification_required` or `redemption_blocked`) is handed to the caller untouched — one request, no refresh, no retry — because it is a server decision, not a session problem, and the server may count a replay against the customer. A `403` with no `code` still refreshes and retries

Point 4 is a behaviour change in 2.0. Before, any non-2xx refresh response ended the session, so a brief server-side blip signed users out.

Requests that need a renewal at the same time share one. If that renewal fails, the requests that were waiting fail with it rather than trying again, and `SessionManager.onAuthenticationFailed()` runs once. That holds for your own `SessionManager` too, including one that keeps the session in `onAuthenticationFailed()`.

A renewal that finishes after the session changed is discarded. If the customer signed out or another customer signed in while the renewal was on its way, the SDK saves nothing, does not call `onAuthenticationFailed()`, and the request that was waiting fails with `SdkError.AuthenticationRequired`. The SDK's own refresh is discarded the same way when a new sign-in replaced the refresh token it was sent with.

`AuthRepository.loginWithRefreshToken` follows points 3 and 4 as well.

The interceptor also adds:
- `Authorization: Basic {base64(clientId:clientSecret)}` for unauthenticated requests
- `x-auth-validation` header (AWS WAF token)
- `accept-currency` and `accept-language` headers from user preferences

### Renewing tokens through your own backend

If your backend owns the token exchange, pass a `TokenRefresher` to `initialize`. Every renewal then calls it instead of `POST /auth/token/`:

```kotlin
EsimplifiedSdk.initialize(
    context = this,
    config = config,
    tokenRefresher = object : TokenRefresher {
        override suspend fun refreshTokens(): RefreshedTokens {
            val tokens = myBackend.renewEsimplifiedTokens()
            return RefreshedTokens(
                accessToken = tokens.access,
                refreshToken = tokens.refresh,
                expiresInSeconds = tokens.expiresIn,
            )
        }
    },
)
```

- The SDK saves the returned tokens through the `SessionManager`, with an expiry of now plus `expiresInSeconds`, keeps the signed-in customer, and retries the request once. `expiresInSeconds` must be the token's real lifetime: the SDK uses it to decide when to renew next. A value below zero is treated as zero, and the token is renewed before the next request.
- A hook that cannot reach its server keeps the customer signed in, the same as the SDK's own renewal. If `refreshTokens()` throws an `IOException` (no connection, a timeout, a dropped connection), or an `SdkError.ApiError` whose `statusCode` is not 400, 401 or 403, the session is **kept**, `onAuthenticationFailed()` is not called, the request fails with that error (`SdkError.NoInternetConnection` when the phone is offline), and the next request calls the hook again.
- A hook whose server refuses the session ends it. If `refreshTokens()` throws `SdkError.AuthenticationRequired`, an `SdkError.ApiError` with `statusCode` 400, 401 or 403, or any other exception that is not an `IOException`, or returns an empty `accessToken`, the SDK calls `SessionManager.onAuthenticationFailed()` once and the request fails with `SdkError.AuthenticationRequired`.
- A hook that is cancelled is not a rejection. If `refreshTokens()` throws a `CancellationException` (for example its own `withTimeout` ran out), the session is **kept**, `onAuthenticationFailed()` is not called, the request fails with `SdkError.Unknown`, and the next request calls the hook again. The 60-second limit below ends the same way.
- Tokens that come back after another customer has signed in are discarded: nothing is saved, `onAuthenticationFailed()` is not called, and the request that was waiting fails with `SdkError.AuthenticationRequired`. The same holds when the customer signed out in the meantime.
- Requests that need a renewal at the same time share one `refreshTokens()` call, whether it succeeds or fails. Requests that were waiting on a failed call fail with it; they do not call the hook again.
- The hook runs on a background thread (`Dispatchers.IO`), never on the main thread. The OkHttp thread sending the request waits for it, and so does every other request that needs a renewal.
- Do not call an `EsimplifiedSdk` repository from the hook. Such a call can need a renewal itself, and would then wait for the hook that is making it. Call your own backend with your own HTTP client.
- The hook has 60 seconds, the same as a normal request. After that the request fails with `SdkError.Unknown`, the session is **kept**, and the next request tries again — the same as a dropped connection during the SDK's own refresh. A hook that blocks its thread without supporting cancellation keeps that thread until it returns, and the SDK does not call the hook again until it has.
- The hook only renews a session; it cannot start one. After your backend signs the customer in, start the session yourself:

```kotlin
EsimplifiedSdk.sessionManager.save(
    Auth.Authenticated(
        user = Customer(id = customerId, email = email),
        expires = LocalDateTime.now().plusSeconds(tokens.expiresIn),
        accessToken = tokens.access,
        refreshToken = tokens.refresh,
    )
)
```

  `user.id` must not be empty. The default `SessionManager` restores a session after a restart only when both the access token and `user.id` are stored, so a session saved with an empty id is signed out on the next launch. Call `userRepository.fetchProfile()` afterwards to fill in the rest of the profile.

Without a hook, renewal works exactly as described above.

### Auth State

```kotlin
sealed interface Auth {
    data object Unauthenticated : Auth
    data class Authenticated(
        var user: Customer,
        val expires: LocalDateTime,
        val accessToken: String,
        val refreshToken: String
    ) : Auth
}
```

Check auth state via:
- `SessionManager.isAuthenticated(): Boolean`
- `SessionManager.getAuthState(): Auth`
- `SessionManager.getAccessToken(): String`
- `SessionManager.getRefreshToken(): String`

`EsimplifiedSdk.sessionManager` is the active `SessionManager`.

### Logout

```kotlin
EsimplifiedSdk.authRepository.logout()
```

Saves `Auth.Unauthenticated` through the `SessionManager` (the default one clears the stored tokens and user data), and drops every cached read so the next user on the device cannot be served the previous user's eSIMs or orders. The cache is emptied the same way when a session ends for any other reason, and when a session is saved for a different customer.

The SDK keeps responses in memory only. Up to 4.x it also kept an OkHttp HTTP cache in `cacheDir/esimplified_http_cache`, which outlived a logout. 5.0.0 has no HTTP cache and deletes that folder the first time a repository is used.

You no longer need to call `EsimplifiedSdk.clearAllCaches()` alongside it; leaving an existing call in place is harmless.

## Custom Storage

By default the SDK stores tokens and session data with the Android Keystore (see [Token Storage](#token-storage)). To use your own storage (e.g., a database or keystore wrapper), implement `SecureStorageProvider` and pass it during initialization:

```kotlin
class MyStorage : SecureStorageProvider {
    override fun secureLoad(key: String, default: String): String { /* ... */ }
    override fun secureSave(value: String, forKey: String) { /* ... */ }
    override fun clearSecureStorage() { /* ... */ }
    override fun <T> load(key: String, default: T): T { /* ... */ }
    override fun <T> save(value: T, forKey: String) { /* ... */ }
}

EsimplifiedSdk.initialize(
    context = this,
    config = config,
    storageProvider = MyStorage()
)
```

## Custom Headers

You can inject additional headers into every SDK request by providing a `customHeadersProvider`:

```kotlin
EsimplifiedSdk.initialize(
    context = this,
    config = SdkConfig(
        // ...
        customHeadersProvider = {
            mapOf(
                "X-Firebase-AppCheck" to getAppCheckToken(),
                "accept-currency" to selectedCurrency,
                "accept-language" to selectedLanguage,
            )
        }
    )
)
```

Write `accept-currency`, `accept-language` and `x-auth-validation` in lowercase exactly as shown. The SDK matches these three by exact name: with `Accept-Currency`, for example, it does not see your value as replacing its own and sends the header twice.

## Release history before 5.0.0

**Removed in 5.0.0:** the notes below describe 4.x and earlier. They name methods, types and settings that 5.0.0 removed or renamed, among them `getPackages`, `getCountriesBy`, `getUser`, `updateCustomerProfile`, `signInWithGoogleResponse`, `NetworkError` and `defaultCacheTtlSeconds`. Do not copy code from them. [MIGRATION.md](MIGRATION.md) maps each one to its 5.0.0 replacement.

### Migrating from 1.x to 2.0

2.0 is a major release because model field types changed. The compiler catches most of it. **One category it does not catch is described under [The silent trap](#2-the-silent-trap-analytics-and-anything-typed-any) — read that section even if your build is green.**

#### 1. Money fields are now `String`

Every money amount now carries the server's decimal text verbatim instead of a parsed `Double`. Display sites use the `String` as-is; arithmetic uses the new `…Value` accessor.

| Model | Field | 1.x | 2.0 | Fix |
|---|---|---|---|---|
| `PackagePlan` | `price` | `Double` | `String` | display: use as-is · arithmetic: `price` → `priceValue` |
| `PackagePlan` | `discountedPrice` | `Double?` | `String?` | display: use as-is · arithmetic: `discountedPrice` → `discountedPriceValue` |
| `PackagePlan` | `purchasePrice` | `Double` | `String` | display: use as-is · arithmetic: `purchasePrice` → `purchasePriceValue` |
| `OrderDetail` | `price` | `Double` | `String` | display: use as-is · arithmetic: `price` → `priceValue` |
| `OrderDetail` | `finalPrice` | `Double` | `String` | display: use as-is · arithmetic: `finalPrice` → `finalPriceValue` |
| `OrderDetail` | `discountAmount` | `Double` | `String` | display: use as-is · arithmetic: `discountAmount` → `discountAmountValue` |
| `Country` | `fromPrice` | `Double?` | `String?` | display: use as-is · arithmetic: `fromPrice` → `fromPriceValue` |

```kotlin
// 1.x
Text("$" + String.format("%.2f", plan.price))
val total = plan.purchasePrice * quantity

// 2.0
Text("$" + plan.price)                          // already formatted by the server
val total = plan.purchasePriceValue * quantity  // Double, for arithmetic
```

`PackagePlan.convertedPrice` is still `Double?` — it is `Double?` in the iOS SDK too, and did not change.

`PackagePlan.purchasePrice`, `isFreePurchase` and `hasDiscount` are now computed properties (`get()`) rather than values fixed at construction. Behaviour is the same; only `copy()` on a hand-built instance now recomputes them.

#### 2. The silent trap: analytics, and anything typed `Any`

A `Map<String, Any>` accepts a `String` exactly as happily as it accepted a `Double`. **Nothing fails to compile, nothing throws at runtime, and the event ships with the wrong type.** Analytics payloads, `Bundle.putString`/`putDouble` pairs, JSON built by hand, and any `Any`-typed builder are all affected.

```kotlin
// Compiles before AND after. Before: numeric 9.99. After: the string "9.99".
analytics.logEvent("purchase", mapOf("value" to order.finalPrice))

// 2.0 — be explicit about the numeric type
analytics.logEvent("purchase", mapOf("value" to order.finalPriceValue))
```

Grep your app for every use of the seven fields in the table above and check each one by hand — not just the ones the compiler flagged:

```bash
grep -rn "\.price\b\|\.finalPrice\b\|\.discountedPrice\b\|\.purchasePrice\b\|\.discountAmount\b\|\.fromPrice\b" app/src
```

This is the one that nearly shipped wrong. Revenue reporting silently changing type is not something a green build will tell you about.

#### 3. `Customer` notification flags (additive — nothing to fix)

`Customer` now carries the eight notification flags the live API actually sends. This is purely additive; no existing `Customer` field was removed or retyped.

| Field | JSON key |
|---|---|
| `receiveMarketingEmail` | `receive_marketing_email` |
| `receiveMarketingPush` | `receive_marketing_push` |
| `receiveAccountEmail` | `receive_account_email` |
| `receiveAccountSms` | `receive_account_sms` |
| `receiveAccountPush` | `receive_account_push` |
| `receivePurchaseEmail` | `receive_purchase_email` |
| `receivePurchasePush` | `receive_purchase_push` |
| `receiveViberMessages` | `receive_viber_messages` |

All eight are `Boolean?` defaulting to `null`, so `null` means "the API did not say", which is distinct from `false`. Treat `null` as unknown, not as off:

```kotlin
val marketingOn = customer.receiveMarketingEmail ?: false
```

Also added: `acquisitionSource: String?`, and `referralCode` now also decodes from the API's `unique_referral_code` key as well as `referral_code`.

#### 4. `getPackageRating()` moved

`PackagesRepository.getPackageRating()` is gone. Use `StoreReviewRepository.fetchStoreReview()`, injected the same way:

```kotlin
// 1.x
val rating = packagesRepo.getPackageRating()

// 2.0
val rating = storeReviewRepo.fetchStoreReview()
```

`RatingApiResponse` gained `reviews: List<Review>?` and `stats: Stats?`, and its previously-required fields now have defaults.

#### 5. Fields that became nullable

Existing call sites need a null check.

| Model | Field | 1.x | 2.0 | Why |
|---|---|---|---|---|
| `AssignedEsim` | `profile` | `EsimProfile` | `EsimProfile?` | An eSIM that has not been provisioned yet has no profile; the whole response used to fail to decode |
| `OrderHistoryItem` | `country` | `Country` | `Country?` | Same — one order without a country used to fail the whole history |
| `CheckStockResponse` | `packageInfo` | `PackagePlan` | `PackagePlan?` | An out-of-stock response may omit the package |
| `VisaRewardsResponse` | `used`, `allowed`, `remaining` | `Int` (default 0) | `Int?` (default `null`) | Distinguishes "the API sent zero" from "the API sent nothing" |

For `VisaRewardsResponse`, use the new `remainingOrAllowed: Int?` (`remaining ?: allowed`) where you previously read `remaining`.

#### 6. New optional parameters on existing methods

All have defaults, so existing calls still compile. They are worth adopting:

- `getEsims` / `getActiveEsims` / `getArchivedEsims`: `showLegacy`, `isPrimary`, `forceRefresh`, `cacheTTL`, `includeBase64QrCode` (on the archived reads `showLegacy` is `Boolean?` — see section 9; it is `Boolean?` on every list read from 3.0.0, see **Changes since 2.0.0**)
- `getEsimByIccid`: `forceRefresh`, `cacheTTL`, `includeBase64QrCode`
- `updateEsim`: `isPrimary`
- `getPackages` / `getTopUpPackages` / `checkStock` / `getCountries` / `getCountriesBy` / `getOrderHistory` / `getOrderDetails` / `getLoyaltyBalance`: `forceRefresh`, `cacheTTL`
- `SdkConfig`: `enableCaching`, `defaultCacheTtlSeconds`

#### 7. Behaviour changes with no signature change

- **`updateEsim` now throws** when the server rejects the write. 1.x called an endpoint typed `Response<…>` and never checked `isSuccessful`, so a rejected rename or archive returned normally and looked like a success. 2.0 throws on a non-2xx response. Any 2xx is a success, whatever language the success message is in. Wrap existing calls in the error handling you already use for other writes.
- **A failed token refresh no longer always ends the session.** Only 400/401/403 (or a missing refresh token) sign the user out; transient server and network failures keep the session and surface an error. If your app has a workaround that re-logs users in after a blip, you can remove it.
- **`updatePreferences()` and `updateCustomerProfile()` now return the server's customer**, re-fetched from `GET api/v2/customer/` after the write, rather than a locally patched copy. If the re-fetch fails, the 1.x local-copy behaviour is used as a fallback, so an update never fails because the follow-up read did. `getUser()` already read from `GET api/v2/customer/` in 1.x and is unchanged apart from keeping a referral code the profile response omits.
- **`getOrderDetails` retries a `pending` order** up to 5 times, one second apart. A checkout screen that polls on its own can stop.
- **Reads are cached in memory.** If your app relies on every call hitting the network, pass `forceRefresh = true` or set `enableCaching = false` in `SdkConfig`.
- **`logout()` now clears every cached read** as well as the session, so a second customer on the same device is never served the first one's eSIMs or orders. 1.x left the cache in place, which is why the 1.x advice was to call `EsimplifiedSdk.clearAllCaches()` on logout. That call is now redundant, and harmless if you keep it.

#### 8. Seven unused request types were removed

These were declared but never used — no repository method took or returned any of them, and no endpoint referenced them. They are gone from `io.esimplified.sdk.model` in 2.0.

| Removed type | Was |
|---|---|
| `EsimRequest` | Request parameters for eSIM list queries |
| `EsimPackageListRequest` | Request for eSIM-specific package list |
| `OrderRequest` | Order query parameters |
| `SearchBody` | Search query payload |
| `CustomerSignIn` | Login request payload (email + password) |
| `AuthResponse` | Legacy session-auth response |
| `RewardActivationRequest` | Reward activation payload |

Nothing replaces them: the repository methods that cover these flows (`EsimRepository.getEsims`, `PackagesRepository.getTopUpPackages`, `OrdersRepository.getOrderDetails`, `CountryRepository.search`, `AuthRepository.login`, `VisaRewardsRepository.activate`) take plain arguments and always did. If your app constructs one of these types, delete the construction — the argument it was feeding is already a parameter on the method you call.

`RestrictedCountry`, `RestrictionType` and `RestrictedFor` are **not** removed. They are decoded by the app from remote config rather than by the SDK, which is why they look unused from inside the SDK.

#### 9. `getArchivedEsims` no longer sends `show_legacy`

`getArchivedEsims` and `getArchivedEsimsResult` now take `showLegacy: Boolean? = null` instead of `showLegacy: Boolean = true`, and `null` means the SDK leaves `show_legacy` out of the request altogether. The archived read now sends `show_archived_esims=true` and no legacy flag, which is what the API expects for that list.

| | 1.x and 2.0-beta | 2.0 |
|---|---|---|
| `getArchivedEsims()` | `…&show_archived_esims=true&show_legacy=true` | `…&show_archived_esims=true` |
| `getArchivedEsims(showLegacy = true)` | `…&show_legacy=true` | `…&show_legacy=true` (unchanged) |
| `getActiveEsims()` | `…&show_legacy=true` | `…&show_legacy=true` (unchanged) |
| `getEsims()` | both legs send `show_legacy=true` | both legs send `show_legacy=true` (unchanged) |

Existing calls that pass `showLegacy = true` to an archived read still compile and still send the flag; they are now redundant and can be dropped. Calls that pass nothing get the new behaviour.

This section describes 2.0. The two rows marked *(unchanged)* changed again in 3.0.0, where the active and combined reads became `Boolean?` as well — see **Changes since 2.0.0**.

**If you implement `EsimRepository` yourself** — a test fake, for instance — update those two overrides to `showLegacy: Boolean?`, or they will no longer override the interface.

The archived list's cache key changed with it: `esims_true_legacyunset_…` when the flag is omitted, `esims_true_legacytrue_…` when it is passed. Only in-memory keys, nothing persisted.

#### 10. Timber is gone, and the SDK no longer logs personal data

The SDK dropped its Timber dependency. If your app was relying on the SDK contributing to your Timber tree, it no longer does.

Two things changed for you:

- **Your dependency graph loses `com.jakewharton.timber:timber`** unless you depend on it yourself. If you use Timber, keep declaring it; the SDK was never the reason it resolved for you, but a transitive `implementation` dependency did carry it onto your runtime classpath.
- **SDK log lines no longer emit by accident.** 1.x called Timber unconditionally, so any app that planted a tree in production — forwarding to Crashlytics, say — received SDK lines it never asked for, including `Login attempt for: {email}` and `Login successful for: {email}`. 2.0 writes to `android.util.Log` only when your app is debuggable or `enableLogging = true`, and no line carries an email, token, ICCID, customer id, order UUID, voucher code or raw body.

To receive SDK lines deliberately, pass `logger` to `SdkConfig` — see [Logging](#logging).

#### Checklist

- [ ] Build, and fix every money-field type error with the `…Value` accessor or the `String` verbatim
- [ ] Grep for the seven money fields and check every `Any`-typed / analytics use by hand
- [ ] Treat the eight new notification flags' `null` as unknown, not `false`
- [ ] Move `getPackageRating()` to `StoreReviewRepository.fetchStoreReview()`
- [ ] Null-check `AssignedEsim.profile`, `OrderHistoryItem.country`, `CheckStockResponse.packageInfo`
- [ ] Handle the exception `updateEsim` can now throw
- [ ] Delete any construction of the seven removed request types
- [ ] Drop the `EsimplifiedSdk.clearAllCaches()` call from your logout path — `logout()` does it
- [ ] Widen every `EsimRepository` implementation of a list read to `showLegacy: Boolean?`
- [ ] Declare Timber yourself if you used it and relied on the SDK pulling it in, and pass `SdkConfig.logger` if you want SDK lines

### Changes since 2.0.0

The changes below are listed separately from the sections above, which describe 2.0 and its migration; everything here is in 4.0.0.

#### Breaking change: `getOrdersPageResult` no longer has a default implementation

`OrdersRepository.getOrdersPageResult` carried a default body so that adding it did not break existing implementations. That default ignored `limit` and `offset`: it called the unpaged `getOrderHistoryResult` and then reported `totalCount` as the size of whatever came back and `hasMore` as permanently `false`.

Nothing the SDK ships ever ran it — `OrdersRepositoryImpl` overrides it and pages correctly — so if you inject the repository we provide, **nothing changes for you**. It only ever executed for someone who writes their own `OrdersRepository` and does not override this method, and for them it silently returned one page and insisted there was no more.

It is now a required member, so the compiler asks for it rather than handing you a fallback that quietly ignores half its arguments.

**If you implement `OrdersRepository` yourself**, add an override. It is a minor release because no calling code changes — this is the interface-method case described under [Versioning](#versioning).

#### `showLegacy` is now `Boolean?` on every eSIM list read

`getEsims`, `getActiveEsims`, `getEsimsResult` and `getActiveEsimsResult` took `showLegacy: Boolean = true`. They now take `showLegacy: Boolean? = null`, matching `getArchivedEsims`, which already did.

The parameter has three cases and the old signature could only express two of them:

| You pass | The request carries | The API returns |
|---|---|---|
| left out, or `null` | no `show_legacy` parameter at all | all **universal** eSIMs, for tenants that `use_universal` |
| set to `false` | `show_legacy=false` | just universal eSIMs |
| set to `true` | `show_legacy=true` | **all** eSIMs, universal and legacy |

**This changes what you get back.** `getEsims()` and `getActiveEsims()` with no arguments used to send `show_legacy=true` and return every eSIM, legacy ones included. They now send nothing and return the universal list. If you want the old result, pass `showLegacy = true` explicitly.

The JVM signature changed from `boolean` to `Boolean`, so a caller compiled against 2.x will not link against this one — recompile rather than swapping the AAR under an already-built app. If you implement `EsimRepository` yourself, widen those four overrides to `Boolean?`.

The three cases occupy three separate cache entries, so a list fetched with one value is never served to a read asking for another.

#### `getOrderHistory` and `getOrderHistoryResult` lost an overload

Both were declared twice on `OrdersRepository`: once without `withLoyaltyPoints`, once with it as a required parameter. They are now a single declaration each, with `withLoyaltyPoints: Boolean = false`:

```kotlin
suspend fun getOrderHistory(
    withLoyaltyPoints: Boolean = false,
    forceRefresh: Boolean = false,
    cacheTTL: Duration = ORDERS_LIST_TTL,
): List<OrderHistoryItem>
```

Every existing call still compiles — `getOrderHistory()`, `getOrderHistory(true)` and `getOrderHistory(withLoyaltyPoints = true)` all resolve to it. The JVM signature changed, so recompile against the new version rather than swapping the AAR under an already-built app. If you implement `OrdersRepository` yourself, delete the now-duplicate override.

One behaviour change: the two forms used to occupy separate cache entries even though they sent the identical request, so `getOrderHistory()` and `getOrderHistory(withLoyaltyPoints = false)` each did their own network call. They now share one entry.

### Changes in 4.0.0

#### Breaking change: response values the API can leave out are nullable

A response model used to fail to decode as a whole when one required value was missing or `null`. One package without a creation date failed the entire eSIM list. Those values are now nullable with a `null` default, so the rest of the response still arrives and the missing value reads as `null`. The SDK does not substitute `0`, `""` or `false` for a value it did not receive.

**What you do:** recompile, and handle `null` wherever the compiler points. Hide the element or show your own placeholder; do not show or report a made-up number.

| Model | Now nullable |
|---|---|
| `PackageDetail` | `dateCreatedEpoch` |
| `PackagePlan` | `price`, `data`, `validityDays`, and the computed `priceValue`, `purchasePrice`, `purchasePriceValue` |
| `OrderDetail` | `customerId`, `packageTypeId`, `packageDataSize`, `packageValidity`, `price`, `finalPrice`, `discountAmount`, and the computed `priceValue`, `finalPriceValue`, `discountAmountValue` |
| `OrderHistoryItem` | `orderNumber`, `packageTypeId`, `finalPrice`, `purchasePrice`, `discountAmount` |
| `OrderInfo` | every value except `orderUuid` |
| `QrCode` | `imageBase64`, `imageUrl` |
| `GiftCardPreviewResponse` | `giftCardPackage` |
| `GiftCardPackage` | `packageTypeId` |
| `KredsQuoteResponse` | `pricing` |
| `KredsQuotePricing` | `orderCurrency` |
| `KredsQuoteOrderCurrency`, `KredsQuoteUsdPricing`, `KredsQuotePreferredPricing` | `total` |
| `KredsQuoteValue` | `amount` |
| `MokafaaOtpInitiateResponse` | `sessionId`, `expiresAt` |

Five values stay required. Four are the object's own identifier: `Customer.id`, `PackagePlan.packageTypeId`, `OrderInfo.orderUuid` and `OrderDetail.orderNumber`. The fifth is `PaymentMethodSetupIntent.clientSecret`, which the card sheet cannot open without. A response that lacks one of them still fails to decode, as before.

Computed values follow their inputs. `PackagePlan.isFreePurchase` is `false` when there is no purchase price, meaning neither `discountedPrice` nor `price` arrived. `isUnlimited` is `false` when `data` is missing. For text that is present but not a number, `priceValue`, `purchasePriceValue`, `finalPriceValue` and `discountAmountValue` still return `0.0` and `discountedPriceValue` still returns `null`, as before.

An order with missing values, other than its order number, now reaches you where the read used to fail. `getOrderDetails` returns it, and `OrderSettlement.Failed.order` carries it where it used to be `null`.

Request bodies are unchanged. So are `CountryCode` and `RestrictedCountry`, which the SDK never decodes from an API response.

### Changes in 3.8.1

**`forgotPassword` no longer fails on a successful reply.** The backend answers a reset request with HTTP 200 and a `detail` line such as "If your email is registered, a password reset link will be sent." `forgotPassword` treated any `detail` as a rejection and threw `SdkError.NetworkError`, so apps showed an error although the email had been sent. It now returns the response for every 2xx reply; the message is on `CustomerForgetPasswordResponse.detail`. Rejections still arrive as `SdkError.NetworkError` with the HTTP status. No calling code changes.

### Changes in 3.8.0

#### Breaking changes

`AuthRepository` gains `signInWithGoogleResponse(…)`. It carries a default body that throws `UnsupportedOperationException`, so an existing implementation or test fake keeps compiling; override it before calling it. `signInWithGoogle` is unchanged. Nothing a caller already writes changes.

#### A read that started before an invalidation no longer caches its result

A cached read that was still waiting on the network when its repository's cache was invalidated, by `invalidateCache()`, `EsimplifiedSdk.clearAllCaches()` or `logout()`, used to store its answer when it arrived. That could put the previous customer's list back after a logout, or the old currency's prices back after a currency change. The read still returns its answer to its caller; it just no longer writes it to the cache. Invalidating one repository does not affect reads in flight on another. `ThemeRepository` reads are not covered: a theme is the same for every customer. Nothing you call changes.

#### Tokens are no longer printed by `toString()`

`GetTokenResponse.toString()` and `Auth.Authenticated.toString()` leave out the access and refresh tokens, so printing either object does not show them. The properties themselves are unchanged.

#### `LocalizationRepository`

`fetchLocalization(include)` reads `GET api/v2/localization/` and returns `Localization(defaultCurrency, currencies, defaultLanguage, languages)`. `include` is `LocalizationInclude.CURRENCIES` or `LocalizationInclude.LANGUAGES` to fetch one list, or left out for both; a list that was not requested comes back empty and its default `null`. Each `SupportedCurrency` carries `code`, `name` and `symbol`; each `SupportedLanguage` carries `code` and `name`.

The endpoint is public, so it works before sign-in. The read is cached for `LOCALIZATION_TTL` (1 h), one entry per `include`, and `fetchLocalizationResult` serves the last list flagged `isStale` when the refresh fails. With nothing cached and a failed read, `fetchLocalization` returns an empty `Localization` and does not throw; use `fetchLocalizationResult` to see the failure. `defaultCurrency` is an empty string when the tenant has none set.

#### `signInWithGoogleResponse` and `GetTokenResponse.newUser`

The backend marks a provider sign-in that created the account with `new_user: true`. `GetTokenResponse` now carries it as `newUser: Boolean?`, and `signInWithGoogleResponse` returns that whole response where `signInWithGoogle` returns only the `Customer`. Both save the session the same way; use the new one when the app needs to tell a sign-up from a sign-in.

### Changes in 3.7.0

#### Breaking changes

`VouchersRepository` gains `previewGiftCard(pin)` and `redeemGiftCard(request)`. Each carries a default body that throws `UnsupportedOperationException`, so an existing implementation or test fake keeps compiling; override them before calling them. Nothing a caller already writes changes.

#### InComm gift cards

A gift card is a retail card with a scratch-off PIN tied to one eSIM plan. Two calls, both on `VouchersRepository`, both returning `Result`:

`previewGiftCard(pin)` posts `/customer/promotions/gift-card/preview/` with `{"pin": …}` and returns `GiftCardPreviewResponse(giftCardPackage)`, the `GiftCardPackage` the PIN unlocks: `packageTypeId`, `name`, `country` (an ISO code such as `"FR"`), `data` (`"3 GB"`) and `validityDays`. It is read-only and repeatable, so call it to show the customer what they are about to claim.

`redeemGiftCard(request)` posts `/customer/promotions/gift-card/redeem/` and spends the card. A signed-in customer sends `GiftCardRedeemRequest(pin)` and nothing else; a guest also sends `firstName`, `lastName`, `email` and `marketingOptIn`. `acquisitionSource` defaults to `"gift-card"`. The `GiftCardRedeemResponse` is one of two shapes:

| Status | Shape | Read it as |
|---|---|---|
| 200 | `redeemed = true`, `orderUUID`, `giftCardPackage`, `redirectUrl` | `isRedeemed`: the order exists and the eSIM is on its way; navigate by `orderUUID` (`redirectUrl` is a storefront path, not for the app) |
| 201 | `success = true`, `message`, `email`, `orderUUID` | `awaitsEmailVerification`: the card is redeemed and the order exists, but the eSIM is delivered after the emailed code is verified through `AuthRepository.verifyEmail` |

Both calls use the Bearer token when a customer is signed in and the client's Basic credentials otherwise, like every other public endpoint, and carry `Accept-Language` and `Accept-Currency` as usual: the first drives the confirmation email, the second sets a new customer's currency.

A rejected card fails with `SdkError.NetworkError` whose `message` is the backend's translated `detail` and whose `apiCode` is one of the new `ApiErrorCode` values: `GIFT_CARD_PIN_REQUIRED`, `GIFT_CARD_INVALID`, `GIFT_CARD_ALREADY_REDEEMED`, `GIFT_CARD_NOT_ACTIVE`, `GIFT_CARD_UNUSABLE` and `GIFT_CARD_PRODUCT_NOT_FOUND` are InComm's verdict on the card (400); `GIFT_CARD_NOT_AVAILABLE` (404) means the tenant has no gift cards; `GIFT_CARD_IN_PROGRESS` (409) and `GIFT_CARD_UNAVAILABLE` (503) mean try again shortly.

The PIN is redacted from SDK log lines like a voucher code.

### Changes in 3.6.0

#### Breaking changes

`PaymentsRepository` gains three methods, `deletePaymentMethod(paymentMethodId)`, `createPaymentMethodSetupIntent()` and `verifyPaymentMethod(paymentMethodId, discountCode)`. Each carries a default body that throws `UnsupportedOperationException`, so an existing implementation or test fake keeps compiling; override them before calling them. `getPaymentMethods` and `payWithStoredPaymentMethod` each gain a trailing `discountCode: String? = null`, and `PackagesRepository.getPackages`, `getPackagesPage` and their `Result` twins each gain a trailing `promoCode: String? = null`; every existing call resolves as before, and an implementation of either interface must add the parameter to its override. Nothing a caller already writes changes.

`PaymentsRepository` also gains `startSmartPayPayment(transactionType, packageTypeId, iccid, loyaltyPointsAmount, redirectUrl)` and `OrdersRepository` gains `awaitSettlement(orderUuid, interval, timeout)`. Both carry a default body, so an existing implementation or test fake keeps compiling. The `startSmartPayPayment` default throws `UnsupportedOperationException`; override it before calling it. Nothing a caller already writes changes.

The default `awaitSettlement` body polls `getOrderDetailsResult` against a real-time deadline, not the coroutine test scheduler. A test fake that never settles will therefore spin for the real `SETTLEMENT_TIMEOUT` (120 s) under `runTest` before it returns `Pending`. Override `awaitSettlement` in the fake, or pass a short `timeout`.

#### Partner-offer card eligibility

`getPaymentMethods(discountCode)` reads `GET /customer/payment-methods/?discount_code=…` and returns only the saved cards eligible for that code, in the same `SavedPaymentMethod` shape. Leaving `discountCode` out, or passing a blank one, sends no query and is the 3.5.0 call.

`verifyPaymentMethod(paymentMethodId, discountCode)` posts `/customer/payment-methods/verify/` with `payment_method_id` and `discount_code` and returns the card when it is eligible. An ineligible card fails with `SdkError.NetworkError` whose `statusCode` is `400` and whose `message` is the backend's `detail`, written to be shown to the user; a card that is not attached to the customer fails with `statusCode` `404`.

#### Saving and removing cards

`createPaymentMethodSetupIntent()` posts `/customer/payment-methods/setup-intent/` with no body and returns `PaymentMethodSetupIntent(clientSecret, customerId, publishableKey)` for Stripe's card-collection sheet. `clientSecret` is required: a response without `client_secret` fails to decode rather than handing Stripe an empty secret. `publishableKey` is null on a backend that does not send it. `deletePaymentMethod(paymentMethodId)` sends `DELETE /customer/payment-methods/{id}/` and returns `DeletePaymentMethodResponse(detail)`, the backend's confirmation (`"Payment method removed."`); any other status throws `SdkError.NetworkError` with that status and the backend's message.

#### Discounted stored-card charges

`payWithStoredPaymentMethod(…, discountCode = "EXAMPLE10")` adds `discount_code` to the `/payments/` body it already sends; without it the body is byte-for-byte the 3.5.0 body. `PaymentRequest.discountCode: String? = null` is the field behind it, serialised only when set, so `getPaymentIntent` callers can send it too.

#### Promo-coded package prices

`getPackages(destination, promoCode = "EXAMPLE10")` and `getPackagesPage(destination, promoCode = "EXAMPLE10")` add `promo_code` to `GET /packages/` so the backend returns the prices under that code. A blank `promoCode` is treated as absent. Each code is cached under its own key, separate from the plain read, and `invalidateCache()` drops both.

#### SmartPay hosted checkout

SmartPay is Bank Muscat's hosted card page. The customer pays in a browser, not in your app, so the flow has three steps:

1. Call `startSmartPayPayment(transactionType, packageTypeId, iccid, loyaltyPointsAmount, redirectUrl)`. `transactionType` is `PaymentRequest.Type.BUY` or `TOP_UP`; `iccid` goes only with a top-up; `redirectUrl` is where SmartPay sends the customer back. It posts `/payments/` with `payment_method = "smartpay"`, the signed-in customer's email, `auto_top_up = false` and `redirect_url`, and returns the same `PaymentResponse` as `getPaymentIntent`, failing the same way.
2. Open `transaction.uri` in a Custom Tab. It is the SmartPay payment page, not a Stripe client secret.
3. SmartPay returns the customer to `https://<tenant host>/order/<n>?id=<uuid>`. Catch that link in your app, read `id` as the order UUID, and call `awaitSettlement(orderUuid)`.

#### `awaitSettlement`

`awaitSettlement(orderUuid, interval = SETTLEMENT_INTERVAL, timeout = SETTLEMENT_TIMEOUT)` checks the order every `interval` (3 s) for up to `timeout` (120 s) and returns an `OrderSettlement`:

| Result | Meaning |
|---|---|
| `Fulfilled(order)` | The order has a non-empty `iccid` and its `payment_status` is `success` (its `order_status` is `success` when `payment_status` is absent or blank) |
| `Failed(order)` | `payment_status` or `order_status` is `failed`, `cancelled`, `canceled`, `declined` or `expired`, compared trimmed and lowercased. `order` is `null` when the full order could not be read (decode failure, request failure or timeout) |
| `Pending` | The outcome is unknown |

`interval` must be greater than zero. A zero or negative `interval` throws `IllegalArgumentException` straight away: it is a programming error, and the one case where a repository method throws something other than an `SdkError`.

`Pending` does not mean the customer did not pay. It means the SDK stopped without an answer: the timeout elapsed or every check failed. Cancelling the calling coroutine cancels the wait as usual (`CancellationException`); no settlement is returned. Show a "we are confirming your payment" state and let the customer check their orders later; do not tell them the payment failed.

Each request is bounded by the time left in the wait, and never by less than one `interval`, so a hung request cannot stall the call indefinitely. The call returns in about `timeout` plus two intervals at most: a probe started at the floor can be followed by a detail fetch at the floor. The SDK reads the full order, and caches it under `ORDER_DETAIL_TTL`, only once it is fulfilled, so a following `getOrderDetails(orderUuid)` costs no extra request while caching is on.

`OrderDetail.isFulfilled` and `OrderDetail.isSettlementFailure` apply the same rules to an order you already hold. They are top-level extension properties in `io.esimplified.sdk.model`, so they need `import io.esimplified.sdk.model.isFulfilled` and `import io.esimplified.sdk.model.isSettlementFailure`.

#### `PaymentRequest` and `OrderDetail`

`PaymentRequest.redirectUrl: String? = null` is added after `storedPaymentMethod`, serialised as `redirect_url` only when set, along with the `PaymentRequest.Method.SMARTPAY` constant (`"smartpay"`). `PaymentMethod.SMARTPAY` decodes the wire value `smartpay` and has `displayName` "SmartPay" and `shouldShowAmount = true`. `OrderDetail.paymentStatus: String? = null` reads `payment_status`.

#### `enableCaching = false` now disables the cache

`SdkConfig(enableCaching = false)` was documented as giving every cache entry a zero TTL, but each repository read passed its own TTL, which overrode the zeroed default, so reads were still served from memory for the full period. The switch now applies to every entry. Apps that relied on the documented behaviour get it without a code change; apps that left caching on see no difference.

### Changes in 3.5.0

#### Breaking changes

`PaymentsRepository` gains two methods, `getPaymentMethods()` and `payWithStoredPaymentMethod(paymentMethodId, transactionType, packageTypeId, iccid)`. Both carry a default body that throws `UnsupportedOperationException`, so an existing implementation or test fake keeps compiling; override them before calling them. Nothing a caller already writes changes.

#### Saved payment methods

`getPaymentMethods()` reads `GET /customer/payment-methods/` with the customer's token and returns the cards the backend has on file as `SavedPaymentMethod(paymentMethodId, cardBrand, cardLast4, cardExpMonth, cardExpYear)`. `cardBrand` is exactly what the backend sends (`"visa"`, lowercase). The list can be empty.

#### One-click top-up with a saved card

`payWithStoredPaymentMethod(paymentMethodId, transactionType, packageTypeId, iccid)` posts `/payments/` with `type`, `package_type_id`, `iccid`, `payment_method = "stripe_intent"`, the signed-in customer's email and `stored_payment_method`. It sends no `auto_top_up`, `save_payment_method` or loyalty fields: the backend charges the stored card itself, so there is no Stripe sheet to show. It returns the same `PaymentResponse` as `getPaymentIntent`, and fails the same way. The backend only accepts `iccid` with `PaymentRequest.Type.TOP_UP`.

#### `PaymentRequest`

`storedPaymentMethod: String? = null` is added and serialised only when set. `autoTopUp` and `savePaymentMethod` are now `Boolean? = null` so a stored-card request can leave them out; a request that sets them sends exactly the body it sent before.

### Changes in 3.4.1

#### A `403` that carries a `code` is never replayed

The interceptor used to refresh the token and resend the request for every `403` except `phone_verification_required`. The backend's redemption risk gate answers `403` with a `code` (`redemption_blocked`, `risk_blocked`, `recaptcha_failed`, …) and counts each refused request as a strike, so the replay turned one strike into two. Any `403` whose body carries a `code` now reaches the caller as a `NetworkError` after a single request, with no refresh. A `401`, or a `403` with no `code`, still refreshes and retries. No API change.

### Changes in 3.4.0

#### API error codes

`SdkError.NetworkError` gains `apiCode: String?`, the `code` field of the error body, and `SdkError.hasApiCode(ApiErrorCode)` compares it against the known codes (`invalid_code`, `code_expired`, `phone_already_verified`, `no_pending_verification`, `too_many_requests`, `provider_error`, `phone_verification_required`). `message` is unchanged.

#### `phone_verification_required` skips the token refresh

A `403` with that code reaches the caller as a `NetworkError`; every other `401` / `403` still refreshes and retries.

#### Popular countries

`CountryRepository.getPopularCountries()` and its `Result` twin read `GET /countries?region=Popular&limit=1000`, cached for 24 h under its own key, in the server's order. Implementers of `CountryRepository` must add it.

#### `Customer.phoneVerified`

Mapped from `phone_verified` and kept across a session restore.

#### `verifyEmail` takes the emailed code

`verifyEmail(email, token = null, orderUUID = null, code = null)` sends whichever values are set. Implementers of `AuthRepository` must update their override; callers using named arguments keep compiling.

#### Unverified email on login

A login rejected because the email was never verified surfaces as a `NetworkError` with `isEmailNotVerified == true` (OAuth `error` `email_not_verified`, or `invalid_grant` with a "not verified" description). The backend has already re-sent the verification code; show the code sheet and retry the login after `verifyEmail(email, code = …)`.

#### `PhoneVerificationRepository`

`sendCode(phoneNumber, channel)` and `verifyCode(code)` for `POST /customer/phone/otp/` and `POST /customer/phone/otp/verify/`.

#### `updateEsim` sends JSON

`PUT /customer/esims/{iccid}/` now carries a JSON body with only the fields you passed. The previous form body made the server treat every boolean you left out as `false`, so a rename cleared `is_primary`, `archived` and `auto_top_up`.

#### Visa reward redeem can target an existing eSIM

`VisaRewardsRepository.activate(token, rewardCode, iccid = null)` sends `iccid` only when given, so a global eSIM reward can top up an eSIM the customer already owns. `VisaRewardsResponse.orderUuid` reads the created order from `redirect_url`. Implementers of `VisaRewardsRepository` must add the parameter.

#### `CheckStockResponse.promoCode` is nullable

It is `null` when the stock check carries no `promo_code`; it used to default to an empty coupon that looked like an applied code.

#### Profile updates send only what changed

`updateProfile` and `updateCustomerProfile` send `first_name`, `last_name`, `new_email` (when the email changed), `phone_number` (when given) and `password` (when given), matching the iOS SDK. `customer_id`, `email`, `full_name` and empty strings are no longer sent.

## Support

For credentials, integration help, or to report a bug, contact:

- **Email:** support@esimplified.io

---

# Building from Source

If you want to verify the SDK builds cleanly or inspect the source:

```bash
git clone https://github.com/eSimplified/esimplified-android-sdk.git
cd esimplified-android-sdk

# Compile the SDK
./gradlew :sdk:assembleRelease

# Run tests
./gradlew test
```

The compiled AAR lands at `sdk/build/outputs/aar/sdk-release.aar`.

## Releasing

Everything in this section describes the SDK's own repository. No client runs any of it — it is here so the published artifact is never a mystery, and so whoever maintains the SDK next does not have to reverse-engineer three workflow files. How to *choose* a version number is under [Versioning](#versioning); this is how that number becomes an artifact on Maven Central.

The published coordinate is `io.github.esimplified:android-sdk:<version>`, and the single source of truth for `<version>` is one line in `sdk/build.gradle.kts`:

```kotlin
mavenPublishing {
    coordinates("io.github.esimplified", "android-sdk", "5.0.0")
}
```

The Koin add-on publishes as `io.github.esimplified:android-sdk-koin`, with its own `coordinates(...)` line in `sdk-koin/build.gradle.kts`.

Gradle pins consumers to an exact version — no ranges, no BOM — so nothing published here reaches an app until someone edits that app's own dependency line.

### What triggers a release

**The version bump landing on `main`.** Nothing else.

`.github/workflows/release.yml` runs on every push to `main`. It reads the coordinate out of `sdk/build.gradle.kts` and asks whether a tag for that version already exists, accepting either `3.4.0` or `v3.4.0`. If the tag exists it stops and says so in the run summary. If it does not, it publishes, tags, and writes the release notes. So a merge that leaves the version alone is a no-op, and a merge that changes it is a release. There is no button to press.

**Pushing a tag by hand publishes nothing.** No workflow listens for tags. Worse, a hand-pushed tag is the tag `release.yml` will then find already present, so it *suppresses* the real release instead of causing one. If you have pushed one, delete it before merging the bump.

### The trap worth knowing: a workflow-created tag triggers nothing

`publish.yml` is `on: workflow_call:`, and `release.yml` invokes it directly (`uses: ./.github/workflows/publish.yml` with `secrets: inherit`). It is deliberately **not** triggered by the tag `release.yml` creates, and it must stay that way.

GitHub does not fire workflows for events raised by a workflow authenticated with the default `GITHUB_TOKEN` — that guard is what stops workflows triggering themselves in a loop. `release.yml` tags through `softprops/action-gh-release`, which uses `GITHUB_TOKEN`, so a publish workflow listening on `on: push: tags:` would never run. The release would tag itself, announce itself, and ship nothing, with no failed job anywhere to explain it.

If someone "tidies" `publish.yml` back into a tag trigger, that is the failure they will get, and it will look like the publish step quietly disappeared. The only alternative to calling it directly is tagging with a personal access token instead of `GITHUB_TOKEN`, which buys another secret to rotate and no benefit. Leave it as a `workflow_call`.

### Cutting a release

1. Merge the work itself to `main` as normal, through PRs. Nothing publishes: the version has not moved.
2. Choose the number. [Versioning](#versioning) has the rules, including the one exception about adding a method to an interface.
3. On a branch, bump the coordinate in `sdk/build.gradle.kts`, and update the version everywhere `README.md` and `SDK_API_REFERENCE.md` print the coordinate. CI fails the build when any of them disagree, so this is not optional bookkeeping.
4. Commit as `chore(release): <version>` and open the PR. CI runs the semver guard, the tests and `assembleRelease` before it can merge.
5. Merge to `main`. `release.yml` takes it from there.

Steps 1 and 3 can be the same PR when the change and the release go together; the workflow only cares that the bump is on `main`.

### What runs, in what order

On the push to `main`, `release.yml` runs three jobs in sequence:

| Job | What it does |
|---|---|
| `check` | Reads the version from `sdk/build.gradle.kts`, and fails the run outright if it cannot. Sets `should_release` to false when a tag for that version already exists. Records the previous tag, which the release notes are written against |
| `publish` | Skipped unless `should_release` is true. Calls `publish.yml`: checkout, JDK 17, `./gradlew test` again, then `./gradlew publishAllPublicationsToMavenCentralRepository`. Publishing goes through the Central Portal with `automaticRelease = true`, so there is no staging repository for anyone to close by hand |
| `release` | Runs `.github/scripts/release-notes.sh` over the commits since the previous tag, sorting them into Breaking changes / Added / Changed / Removed / Fixed / Other by conventional-commit type, then creates the tag and the GitHub release at that commit |

`ci.yml` runs on the same push, and on the PR before it: the semver guard, `./gradlew test`, `./gradlew assembleRelease`, a JUnit report, and a check that the coordinate printed in `README.md` and `SDK_API_REFERENCE.md` matches the one in the build file.

Signing keys and Sonatype credentials live in the repository's GitHub secrets — `SONATYPE_USERNAME`, `SONATYPE_PASSWORD`, `GPG_KEY_ID`, `GPG_PASSWORD`, `GPG_SIGNING_KEY` — and are read only inside `publish.yml`. They are on no machine, and nothing local needs them: the build only signs when a signing key is supplied, so `publishToMavenLocal` works without one.

### The semver guard

`ci.yml` compares the version in the build file against the latest tag. If it has not moved, the job does nothing. If it has, it scans the commits in between for the conventional-commit breaking marker — `type(scope)!:` or a `BREAKING CHANGE:` subject — and fails the build, naming them, if any are there while the major stayed the same.

`.github/breaking-exemptions` is the one escape hatch: a short SHA and a written reason, one per line. It is for a commit marked `!` that turns out not to break callers — typically a change that only affects someone implementing one of our interfaces rather than calling them. A listed commit is cleared with its reason printed into the run log, and the change still appears under **Breaking changes** in the release notes whatever the version number says. The file is an audit trail, not a mute button.

### Verifying a release landed

1. The Actions run for that push to `main` is green **and its `publish` job actually ran**. A skipped `publish` means the tag already existed and nothing was published.
2. A GitHub release exists for the version, with generated notes.
3. The artifact appears on [Maven Central](https://central.sonatype.com/artifact/io.github.esimplified/android-sdk), and the badge at the top of this README moves to the new version.

Step 3 lags, sometimes by a good while. The workflow finishing means Central accepted the upload, not that the artifact is resolvable yet — validation, indexing, the search UI and the badge all catch up afterwards, in that rough order. A green workflow and a build that cannot resolve the new version a minute later means wait, not broken. Do not re-run anything on the strength of it.

### When it fails halfway

The three jobs are not one transaction, so where it stopped decides what to do.

| Where it stopped | What exists | What to do |
|---|---|---|
| `check` could not read the coordinate | Nothing published, nothing tagged | Fix the `coordinates(...)` line and push again |
| `publish` failed — tests, signing, credentials, or a Central rejection | Nothing published, no tag, `release` skipped | Fix the cause and push again. The same version re-runs cleanly, because no tag was created |
| `publish` succeeded, `release` failed | Published to Central, **not tagged**, no GitHub release | Do not bump the version and do not re-run the workflow: republishing the same coordinate is rejected as a duplicate. Create the tag and the GitHub release by hand at that commit, with notes from `.github/scripts/release-notes.sh <version> <previous tag>` |
| Everything green, artifact not resolvable | Published and tagged | Wait. See above |

A version that has reached Maven Central can never be replaced or withdrawn. Anything wrong with it is fixed by releasing another version, never by republishing that one.

### Testing against an unreleased SDK

Local development goes nowhere near the above:

```bash
./gradlew publishToMavenLocal
```

That installs to `~/.m2/repository/io/github/esimplified/android-sdk/<version>/`, unsigned and with no credentials. The consuming app picks it up by adding `mavenLocal()` to the repositories in its `settings.gradle.kts`, ahead of `mavenCentral()`.

Give a local build a version nobody could mistake for a published one, such as `2.3.0-SNAPSHOT` — and keep that version off `main`, because the release workflow will happily try to publish whatever string it finds.

## ProGuard

The SDK ships consumer ProGuard rules (`consumer-rules.pro`) that are automatically applied to consuming apps during their release builds. Consuming apps do not need to add any additional ProGuard rules for the SDK.

## Tech Stack

| Library | Version | Purpose |
|---|---|---|
| Kotlin | 2.2.20 compiler, language and API version 2.1 | Language |
| kotlinx.serialization | 1.8.1 | JSON serialization/deserialization |
| kotlinx.coroutines | 1.10.2 | Asynchronous operations |
| Retrofit | 2.11.0 | HTTP client |
| OkHttp | 4.12.0 | HTTP transport + interceptors |
| Android Keystore | Platform | Token storage encryption |
| Koin (`sdk-koin` add-on only) | 4.0.4 | Optional dependency injection module |
| Android Gradle Plugin | 8.13.2 | Build tooling |

## License

Proprietary — © 2026 eSimplified Ltd. See [LICENSE](LICENSE) for the full terms.

Use of the SDK requires API credentials issued by eSimplified and is governed by your commercial agreement.
