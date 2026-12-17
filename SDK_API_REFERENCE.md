# eSimplified Android SDK — API Reference

For client teams integrating the SDK into an Android app. Covers installation, configuration, every repository method available to you, and the full shape of every model the API returns.

Documents `io.github.esimplified:android-sdk:5.0.0`, the version on Maven Central.

For a shorter tour with worked examples, see [README.md](README.md). This document is the complete reference.

For the same journey as slides, see the [Integration guide (PDF)](docs/eSimplified-Android-SDK-integration-guide.pdf).

Upgrading from 4.x? Read [MIGRATION.md](MIGRATION.md). It lists every breaking change in 5.0.0 with a before and after.

Upgrading from 1.x? Also read [Migrating from 1.x to 2.0](README.md#migrating-from-1x-to-20) in the README — money fields changed type, seven unused request types were removed (`EsimRequest`, `EsimPackageListRequest`, `OrderRequest`, `SearchBody`, `CustomerSignIn`, `AuthResponse`, `RewardActivationRequest`), and the compiler does not catch every call site.

---

## Contents

1. [Requirements](#1-requirements)
2. [What you need from eSimplified](#2-what-you-need-from-esimplified)
3. [Installing the SDK](#3-installing-the-sdk)
    - 3b. [Which versions you will receive](#3b-which-versions-you-will-receive)
4. [Configuring and creating the SDK](#4-configuring-and-creating-the-sdk)
5. [Keeping the customer signed in](#5-keeping-the-customer-signed-in)
6. [Making your first call](#6-making-your-first-call)
    - 6b. [The full purchase journey](#6b-the-full-purchase-journey)
    - 6c. [Installing the eSIM](#6c-installing-the-esim)
    - 6d. [Signing out](#6d-signing-out)
7. [Error handling](#7-error-handling)
8. [Caching](#8-caching)
9. [Repository reference](#9-repository-reference)
    - 9b. [Supporting types](#9b-supporting-types)
    - 9d. [HTTP endpoints behind each method](#9d-http-endpoints-behind-each-method)
10. [Model reference](#10-model-reference)
    - 10b. [Customer and profile](#10b-customer-and-profile-models)
    - 10c. [Tokens](#10c-token-models)
    - 10d. [Catalogue and eSIM](#10d-catalogue-and-esim-models)
    - 10e. [Orders and payments](#10e-order-and-payment-models)
    - 10f. [Loyalty and Kreds](#10f-loyalty-and-kreds-models)
    - 10g. [Mokafaa](#10g-mokafaa-models)
    - 10h. [Rewards, vouchers and content](#10h-rewards-voucher-and-content-models)
    - 10i. [Errors](#10i-error-models)

[Support](#support)

---

## 1. Requirements

| | |
|---|---|
| Platform | Android 8.0 (API 26) or newer — the SDK sets `minSdk 26` |
| `compileSdk` | Anything that supports `minSdk 26`. The AAR sets no floor of its own |
| Kotlin | 2.1 or newer. The SDK is compiled with Kotlin language and API version 2.1 and depends on `kotlin-stdlib` 2.1.21 |
| Java | 17. The AAR ships class file version 61, so your module needs `compileOptions` and Kotlin `jvmTarget` at 17, built with JDK 17 or newer |
| Dependency injection | None. Repositories are properties on `EsimplifiedSdk`. Koin users can add the optional [Koin add-on](#koin-add-on-optional) |
| Permission | `android.permission.INTERNET`, declared by your app |

The SDK brings Retrofit, OkHttp, kotlinx.serialization and kotlinx.coroutines transitively at runtime. It declares them `implementation`, so none of them land on your compile classpath and none of them need declaring unless your own code uses them directly. Token storage uses the Android Keystore, which is part of the platform.

The SDK registers no components, needs no `Application` subclass of its own, and asks for no runtime permissions. Its manifest contributes one `<meta-data>` entry, `com.google.android.backup.api_key` with the value `unused`; if your app declares that key with a different value, resolve the merge with `tools:replace="android:value"` on your own entry.

## 2. What you need from eSimplified

Before you write any code, ask your eSimplified contact for:

| Value | Used for |
|---|---|
| **Client name** | Identifies your tenant. Becomes the first label of the API host, e.g. `acme` → `https://acme.live.esimplified.io` |
| **Client ID** and **Client secret** | Basic auth for unauthenticated calls, and the OAuth exchange when a customer signs in |
| **AWS WAF token** | Sent as `x-auth-validation`. It defaults to `""`, so the SDK compiles and runs without it, but requests are rejected wherever the WAF is enforcing — ask |
| **Environment** | `STAGING`, `TESTING` or `PRODUCTION` |

Treat the client secret as a secret. Do not ship any of these as string literals — they are trivially extractable from a shipped APK. Fetch them at launch from a server-controlled source, Firebase Remote Config being the usual choice, so credentials can be rotated without an app release.

## 3. Installing the SDK

The SDK is published to Maven Central, which every Gradle project already resolves. No extra repositories and no authentication.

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
    kotlinOptions { jvmTarget = "17" }
}
```

That one line is all the SDK needs. It has no dependency injection framework of its own.

If your app uses Koin and you want the repositories in its graph, add the optional add-on as well:

```kotlin
dependencies {
    implementation("io.github.esimplified:android-sdk-koin:5.0.0")
}
```

The add-on brings `koin-core` 4.0.4 as an `api` dependency, so `Module` and `startKoin` are on your compile classpath. Keep your own Koin artifacts on a compatible 4.x version. See [Koin add-on (optional)](#koin-add-on-optional).

Then the permission, which must come from your app because the SDK's manifest declares none:

```xml
<!-- AndroidManifest.xml (app) -->
<uses-permission android:name="android.permission.INTERNET" />
```

Without it Android refuses the socket and every call fails with a `SecurityException`, reaching you as `SdkError.Unknown` on a `…Result` read and thrown on a plain read.

## 3b. Which versions you will receive

Gradle pins you to an exact version. `implementation("io.github.esimplified:android-sdk:5.0.0")` resolves to 5.0.0 and nothing else — there are no version ranges and no BOM in these instructions — so a new release never reaches your build until someone on your team edits that number. Nothing in this section can happen to you without that edit; it describes what you are choosing between when you make it.

| What changed | Version goes | What you do |
|---|---|---|
| A fix | 2.1.0 → 2.1.1 | Nothing |
| Something added | 2.1.0 → 2.2.0 | Nothing |
| Something you call changed or went away | 2.1.0 → 3.0.0 | Update your code, then raise the version you depend on |

Those numbers are illustrative. 5.0.0 is the version this document describes. If you use the Koin add-on, give it the same version as the core SDK.

The convention follows our commit messages. A `fix:` commit is a patch, a `feat:` commit is a minor, and the major only moves for a change that breaks **callers** — a method you call renamed, removed, or given a new required parameter. Such commits carry a `!`, as in `refactor(orders)!:`.

**The exception is implementing our interfaces.** A minor release can add a method to a repository interface. Your calling code is unaffected, but anyone who writes their own implementation of a repository interface, or a test fake, gains a missing override. [Changes since 2.0.0](README.md#changes-since-200) is an example: collapsing the `getOrderHistory` overloads leaves every call site compiling and asks implementers to delete a now-duplicate override. Changes of that kind are always listed under **Breaking changes** at the top of the release notes, whatever the version number says, so they are never a surprise.

Kotlin gives this SDK an advantage its iOS counterpart does not have. Interface methods can carry default parameter values, so when we add a parameter we give it a default and existing implementations keep working untouched — which is exactly how the optional parameters listed in [New optional parameters on existing methods](README.md#6-new-optional-parameters-on-existing-methods) were added. Swift cannot do that, which is why the iOS SDK meets this problem in a form Android largely avoids.

CI enforces the rule: a version bump that keeps the major while carrying commits marked breaking fails the build.

## 4. Configuring and creating the SDK


### EsimplifiedSdk.initialize()

```kotlin
EsimplifiedSdk.initialize(
    context: Context,
    config: SdkConfig,
    storageProvider: SecureStorageProvider? = null,
    sessionManager: SessionManager? = null,
    tokenRefresher: TokenRefresher? = null,
)
```

| Parameter | Type | Required | Description |
|-----------|------|----------|-------------|
| context | Context | Yes | Application context |
| config | SdkConfig | Yes | SDK configuration |
| storageProvider | SecureStorageProvider | No | Custom token storage. Omit it and the SDK uses its own Android Keystore storage. See [Keeping the customer signed in](#5-keeping-the-customer-signed-in) |
| sessionManager | SessionManager | No | Custom session handler. Omit it and the SDK uses its own, backed by `storageProvider` |
| tokenRefresher | TokenRefresher | No | Your own token renewal. Omit it and the SDK renews tokens with `POST auth/token/`. See [Renewing tokens through your own backend](#renewing-tokens-through-your-own-backend) |

Call it once, in `Application.onCreate()`. With the default storage it throws `SecureStorageInitException` if the Keystore cannot be opened even after the SDK wipes its storage and retries once; the SDK is then not initialized, so call `initialize` again with your own `storageProvider`. Calling it again replaces the configuration and rebuilds the repositories.

### Repositories

Every repository is a property on `EsimplifiedSdk`. The SDK builds them the first time you read one after `initialize`, and returns the same instances after that. Reading one before `initialize` throws `IllegalStateException`.

| Property | Type |
|---|---|
| `EsimplifiedSdk.authRepository` | `AuthRepository` |
| `EsimplifiedSdk.userRepository` | `UserRepository` |
| `EsimplifiedSdk.countryRepository` | `CountryRepository` |
| `EsimplifiedSdk.packagesRepository` | `PackagesRepository` |
| `EsimplifiedSdk.esimRepository` | `EsimRepository` |
| `EsimplifiedSdk.ordersRepository` | `OrdersRepository` |
| `EsimplifiedSdk.paymentsRepository` | `PaymentsRepository` |
| `EsimplifiedSdk.promoCodeRepository` | `PromoCodeRepository` |
| `EsimplifiedSdk.loyaltyRepository` | `LoyaltyRepository` |
| `EsimplifiedSdk.notificationRepository` | `NotificationRepository` |
| `EsimplifiedSdk.visaRewardsRepository` | `VisaRewardsRepository` |
| `EsimplifiedSdk.phoneVerificationRepository` | `PhoneVerificationRepository` |
| `EsimplifiedSdk.vouchersRepository` | `VouchersRepository` |
| `EsimplifiedSdk.themeRepository` | `ThemeRepository` |
| `EsimplifiedSdk.faqAndSupportRepository` | `FaqAndSupportRepository` |
| `EsimplifiedSdk.marketingRepository` | `MarketingRepository` |
| `EsimplifiedSdk.localizationRepository` | `LocalizationRepository` |
| `EsimplifiedSdk.storeReviewRepository` | `StoreReviewRepository` |

```kotlin
val esims = EsimplifiedSdk.esimRepository.getActiveEsims()
```

Pass the interface into your own classes so tests can swap in a fake:

```kotlin
class StoreViewModel(
    private val countries: CountryRepository = EsimplifiedSdk.countryRepository,
) : ViewModel()
```

### EsimplifiedSdk.VERSION

`const val VERSION: String`, the SDK version, `"5.0.0"` in this release. Useful in logs and bug reports.

### SdkConfig

```kotlin
SdkConfig(
    environment: SdkEnvironment,
    clientName: String,
    apiVersion: String = "v2",
    clientId: String,
    clientSecret: String,
    awsWafToken: String = "",
    enableLogging: Boolean = false,
    customHeadersProvider: (() -> Map<String, String>)? = null,
    enableCaching: Boolean = true,
    logger: SdkLogger? = null
)
```

| Parameter | Type | Default | Meaning |
|---|---|---|---|
| `environment` | `SdkEnvironment` | — | `STAGING`, `TESTING` or `PRODUCTION`. Selects the API host |
| `clientName` | `String` | — | Your tenant name, the first label of the API host |
| `apiVersion` | `String` | `"v2"` | API version path segment. Leave as the default unless told otherwise |
| `clientId` | `String` | — | Basic-auth user and OAuth client id |
| `clientSecret` | `String` | — | Basic-auth password and OAuth client secret |
| `awsWafToken` | `String` | `""` | Sent as the `x-auth-validation` header when non-empty |
| `enableLogging` | `Boolean` | `false` | Turns on the SDK's own diagnostics and the OkHttp request/response logger. Debug builds only |
| `customHeadersProvider` | `(() -> Map<String, String>)?` | `null` | Extra headers added to every request. This is where `accept-language` and `accept-currency` belong |
| `enableCaching` | `Boolean` | `true` | Turns the in-memory response cache on or off |
| `logger` | `SdkLogger?` | `null` | Receives the SDK's own log lines. See [`SdkLogger`](#sdklogger) |

`SdkConfig`'s primary constructor is `internal`; the constructor above is the public one, and the one to use.

### SdkEnvironment

| Value | Description |
|-------|-------------|
| `STAGING` | `https://{clientName}.stage.esimplified.io` |
| `TESTING` | `https://{clientName}.test.esimplified.io` (short token lifetimes, for auth testing) |
| `PRODUCTION` | `https://{clientName}.live.esimplified.io` |

### Language and currency

The API localises and prices responses from request headers, not from a parameter.

Once a customer is signed in the SDK sends `accept-language` and `accept-currency` for you, taken from `Customer.preferredLanguage` and `Customer.preferredCurrency`. Change them with `UserRepository.updatePreferences(preferredLanguage, preferredCurrency)`.

Before sign-in, or to override the stored preference, supply them through `customHeadersProvider`: when your provider returns `accept-language` or `accept-currency`, the SDK does not add the stored preference for that header. Write these names, and `x-auth-validation`, in lowercase exactly as shown: the SDK matches them by exact name, so `Accept-Currency` is not recognised as an override and the header is sent twice.

```kotlin
SdkConfig(
    // …
    customHeadersProvider = {
        mapOf(
            "accept-language" to Settings.languageCode,
            "accept-currency" to Settings.currencyCode,
        )
    },
)
```

The provider is called on every request, so it picks up the customer's current choice without re-initialising the SDK. `x-auth-validation` returned from it overrides `awsWafToken`; every other key is added as-is. An exception thrown inside the provider is swallowed and the request goes out without the custom headers.

### Koin add-on (optional)

The artifact `io.github.esimplified:android-sdk-koin:5.0.0` adds one function:

```kotlin
fun EsimplifiedSdk.koinModule(): org.koin.core.module.Module
```

It is an extension function in package `io.esimplified.sdk`, so a file outside that package needs `import io.esimplified.sdk.koinModule`. `EsimplifiedSdk.initialize` must run before Koin resolves a repository:

```kotlin
import io.esimplified.sdk.EsimplifiedSdk
import io.esimplified.sdk.koinModule

startKoin {
    modules(EsimplifiedSdk.koinModule(), yourAppModule)
}
```

The module holds the 18 repositories as `factory` definitions that read the matching `EsimplifiedSdk.<name>Repository` property, so each lookup returns the same instance as the property, also after `initialize` is called again. It holds nothing else: no `OkHttpClient`, `Json` or `SessionManager`. Use `EsimplifiedSdk.sessionManager` for the session.

Repositories are then injected the ordinary way:

```kotlin
class StoreViewModel(
    private val countryRepo: CountryRepository,
) : ViewModel()
```

or resolved directly with `koinInject()` in Compose, or `get()` / `by inject()`
elsewhere.

### EsimplifiedSdk.clearAllCaches()

Drops every cached read. `AuthRepository.logout()` already does this, so call it directly only when you want a clean slate without ending the session.

### SdkLogger

`SdkConfig(logger = …)` takes an implementation of:

```kotlin
fun interface SdkLogger {
    fun log(level: SdkLogLevel, message: String, throwable: Throwable?)
}

enum class SdkLogLevel { DEBUG, WARNING, ERROR }
```

Supply one to route the SDK's own diagnostics into your logging, and it receives every line regardless of build type:

```kotlin
SdkConfig(
    environment = SdkEnvironment.PRODUCTION,
    clientName = "acme",
    clientId = clientId,
    clientSecret = clientSecret,
    logger = { level, message, throwable ->
        when (level) {
            SdkLogLevel.ERROR -> Log.e("MyApp", message, throwable)
            SdkLogLevel.WARNING -> Log.w("MyApp", message, throwable)
            SdkLogLevel.DEBUG -> Log.d("MyApp", message, throwable)
        }
    },
)
```

Leave it null and the SDK writes to `android.util.Log` under the tag `EsimplifiedSdk`, only when the app is debuggable or `enableLogging = true`. The SDK has no logging dependency, and no line carries an email, token, ICCID, customer id, order UUID, voucher code or raw body.

### EsimplifiedSdk.sessionManager

The active `SessionManager`, for reading auth state outside a repository.

---

## 5. Keeping the customer signed in

The SDK persists the session for you. `EsimplifiedSdk.initialize` takes two optional collaborators, and supplying neither is a valid choice:

- **`SecureStorageProvider`** — where tokens are written. Omit it and the SDK uses its own storage backed by the Android Keystore: values are encrypted with AES-256-GCM and key names are hashed with HMAC-SHA256, both with keys held in the Keystore. Supply your own only if you already own a secure store. It never falls back to plaintext: if the Keystore cannot be opened, the SDK wipes its storage and tries once more, and if that also fails `initialize` throws `SecureStorageInitException`. The SDK is then not initialized and there is no session to sign out of: catch the exception and call `initialize` again with your own `storageProvider`. The customer signs in again.
- **`SessionManager`** — how auth state is decided and observed. Omit it and the SDK uses its own, which reads and writes through whichever `SecureStorageProvider` is in play. Supply your own when the session already lives in your app.

```kotlin
EsimplifiedSdk.initialize(
    context = this,
    config = config,
    storageProvider = MyKeystoreStorage(this),
    sessionManager = MySessionManager(),
)
```

Full method lists for both are in [Supporting types](#9b-supporting-types).

Token refresh is automatic. An access token within five minutes of expiry is refreshed before the request goes out — for a token the SDK issued through a renewal, within a fifth of its lifetime when that is shorter, so a 120-second token is renewed in its last 24 seconds rather than before every request — and a 401, or a 403 with no `code` in the body, on an authenticated request triggers one refresh-and-retry. A 403 whose body carries a `code` is a server decision and is handed to the caller after a single request, with no refresh. Concurrent calls share a single refresh rather than racing it, and when that refresh fails the calls that were waiting fail with it instead of refreshing again. A refresh the server rejects ends the session — `SessionManager.onAuthenticationFailed()` fires and the state becomes `Auth.Unauthenticated` — while a network failure during refresh does not.

Read the current state anywhere with `EsimplifiedSdk.sessionManager`:

```kotlin
when (val state = EsimplifiedSdk.sessionManager.getAuthState()) {
    is Auth.Authenticated -> showAccount(state.user)
    Auth.Unauthenticated -> showSignIn()
}
```

### The default storage changed in 5.0.0

Up to 4.x the default storage was AndroidX `EncryptedSharedPreferences`. 5.0.0 replaces it with the Keystore storage described above and deletes the old file when `initialize` runs. Nothing is carried over, so an app that relies on the default storage signs its customer out once after the update. Apps that pass their own `storageProvider` are not affected.

### Renewing tokens through your own backend

By default the SDK renews an access token itself with `POST auth/token/` and the stored refresh token. If your backend owns the token exchange, pass a `TokenRefresher` to `initialize` instead:

```kotlin
interface TokenRefresher {
    suspend fun refreshTokens(): RefreshedTokens
}

data class RefreshedTokens(
    val accessToken: String,
    val refreshToken: String,
    val expiresInSeconds: Long,
)
```

```kotlin
EsimplifiedSdk.initialize(
    context = this,
    config = config,
    tokenRefresher = object : TokenRefresher {
        override suspend fun refreshTokens(): RefreshedTokens {
            val tokens = myBackend.renewEsimplifiedTokens()
            return RefreshedTokens(tokens.access, tokens.refresh, tokens.expiresIn)
        }
    },
)
```

When the hook is set:

- Every renewal calls `refreshTokens()` instead of `POST auth/token/`: the one before a request when the token is close to expiry, and the one after a 401, or a 403 with no `code`.
- The SDK saves the returned tokens through the `SessionManager`, with an expiry of now plus `expiresInSeconds`, and keeps the signed-in customer. It then sends the request with the new access token. A request that got a 401 or 403 is retried once. `expiresInSeconds` must be the token's real lifetime: the SDK uses it to decide when to renew next. A value below zero is treated as zero, and the token is renewed before the next request.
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

The hook is only used while a customer is signed in. Without a hook, renewal works exactly as described above.

## 6. Making your first call

Repositories are properties on `EsimplifiedSdk`. Every read below works without a signed-in customer except the eSIM list.

```kotlin
class StoreViewModel(
    private val countryRepo: CountryRepository = EsimplifiedSdk.countryRepository,
    private val packagesRepo: PackagesRepository = EsimplifiedSdk.packagesRepository,
    private val esimRepo: EsimRepository = EsimplifiedSdk.esimRepository,
    private val authRepo: AuthRepository = EsimplifiedSdk.authRepository,
) : ViewModel() {

    fun load(email: String, password: String) = viewModelScope.launch {
        val countries = countryRepo.getCountries()
        val packages = packagesRepo.getPackagesPage(Destination(code = "ZA", slug = "south-africa")).packages

        authRepo.login(email = email, password = password)
        val esims = esimRepo.getActiveEsims()
    }
}
```

## 6b. The full purchase journey

The SDK gets you an order. It does **not** take the payment and it does **not** install the eSIM — both of those happen in your app. This is the whole journey, with the handoffs marked.

```kotlin
suspend fun buy(
    countryRepo: CountryRepository,
    packagesRepo: PackagesRepository,
    authRepo: AuthRepository,
    paymentsRepo: PaymentsRepository,
    ordersRepo: OrdersRepository,
    email: String,
    password: String,
) {
    // 1. Browse, no sign-in needed
    val countries = countryRepo.getCountries()
    val packages = packagesRepo.getPackagesPage(Destination(code = "ZA", slug = "south-africa")).packages
    val plan = packages.first()

    // 2. The customer must be signed in to buy
    val customer = authRepo.login(email = email, password = password).user ?: return

    // 3. Ask the API to create a payment
    val payment = paymentsRepo.getPaymentIntent(
        PaymentRequest(
            type = PaymentRequest.Type.BUY,          // TOP_UP to top an existing eSIM up
            iccid = null,                            // the eSIM's ICCID when topping up
            customer = customer.details(),
            packageTypeId = plan.packageTypeId.toInt(),
            paymentMethod = PaymentRequest.Method.STRIPE_INTENT,
            autoTopUp = false,
            savePaymentMethod = true,
        )
    )
    val transaction = payment.transaction ?: return

    // 4. YOUR APP takes the payment — the SDK stops here
    //    transaction.zeroCharge == true → nothing to pay, skip straight to step 5
    //    otherwise hand these to the Stripe Android SDK:
    //      transaction.publishableKey, transaction.uri (the client secret),
    //      transaction.ephemeralKey, transaction.customerRef

    // 5. Once Stripe reports success, read the order
    val orderUuid = transaction.orderId ?: return
    val order = ordersRepo.getOrderDetails(orderUuid = orderUuid, forceRefresh = true)

    // 6. YOUR APP installs the eSIM — see "Installing the eSIM" below
    //    order.smDpAddress, order.activationCode

    // 7. Tell the API the conversion is recorded, so it is not counted twice
    ordersRepo.trackOrder(orderUuid = orderUuid)
}
```

`customer.details()` is an extension on `Customer` declared in its companion, so it needs one import:

```kotlin
import io.esimplified.sdk.model.Customer.Companion.details
```

Build a `CustomerDetails` by hand instead if you are buying for a customer you did not just fetch.

`login` returns the whole `GetTokenResponse`. Its `user` is always set when `login` returns; the type is nullable only because the same model describes a failed exchange.

`trackOrder` throws an `SdkError` when the call fails. The order is already paid by then, so log the failure rather than showing the customer an error.

### An order is not ready the instant it is paid

Provisioning is asynchronous. Immediately after payment the order comes back with `orderStatus` `"pending"` and **no** `qrCode`, `smDpAddress`, `activationCode` or `esimProfile` — every one of those is nullable for exactly this reason. Call `awaitSettlement(orderUuid)`, which polls every 3 seconds for up to 120 seconds and gives the wait a deadline (the call returns in about the timeout plus two intervals at most):

```kotlin
suspend fun awaitProvisionedOrder(
    ordersRepo: OrdersRepository,
    orderUuid: String,
): OrderDetail? =
    when (val settlement = ordersRepo.awaitSettlement(orderUuid)) {
        is OrderSettlement.Fulfilled -> settlement.order
        is OrderSettlement.Failed -> null
        OrderSettlement.Pending -> null
    }
```

On `Failed`, tell the customer the payment did not complete. On `Pending` the outcome is unknown, not unpaid: tell the customer you are still confirming rather than sending them into an install that cannot succeed. Their payment is safe and the order completes server-side.

`Fulfilled` guarantees a non-empty `iccid` and a success status. It does not guarantee install credentials, so before starting an install check `settlement.order.smDpAddress` and `settlement.order.activationCode` for null and fall back to showing the order as ready without an install button when either is missing.

## 6c. Installing the eSIM

The SDK hands you the credentials; Android does the install. There is no SDK call for this — you launch the platform's LPA (Local Profile Assistant) yourself.

**1. A compatibility check**, so you do not offer installation on a device that cannot do it:

```kotlin
fun isDeviceEsimCapable(context: Context): Boolean {
    val hasEuiccFeature = context.packageManager
        .hasSystemFeature(PackageManager.FEATURE_TELEPHONY_EUICC)
    val euiccManager = context.getSystemService(EuiccManager::class.java)
    return hasEuiccFeature || euiccManager?.isEnabled == true
}
```

**2. The install itself.** Android exposes eSIM provisioning through a universal link that the system LPA handles. Build the activation string in LPA format from the order's credentials and start it as an `ACTION_VIEW` intent — the system takes over from there and shows its own UI:

```kotlin
fun installEsim(context: Context, smDpAddress: String, activationCode: String): Boolean {
    val cardData = "LPA:1\$$smDpAddress\$$activationCode"
    val uri = Uri.Builder()
        .scheme("https")
        .authority("esimsetup.android.com")
        .path("/esim_qrcode_provisioning")
        .appendQueryParameter("carddata", cardData)
        .build()
    return try {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
        true
    } catch (e: Exception) {
        false
    }
}
```

The `carddata` value is exactly what a printed eSIM QR code encodes: the literal `LPA:1`, the SM-DP+ address, and the matching ID, separated by `$`. In Kotlin that first `$` has to be escaped, which is why the string reads `"LPA:1\$$smDpAddress\$$activationCode"`.

Catch the failure rather than assuming it works. `startActivity` throws `ActivityNotFoundException` on a device with no LPA, and some OEM builds refuse the link even when `EuiccManager` reports eSIM support.

**3. Always offer a manual fallback.** Render `order.qrCode` as a QR image — or show `order.qrCodeImageBase64`, which the API returns as a base64-encoded image — for scanning on another device, and show `order.smDpAddress` and `order.activationCode` as text so the customer can type them into Settings. Some customers install on a second phone, and some devices refuse the direct install.

`EsimRepository.getEsimByIccid` exposes the same credentials for an eSIM the customer already owns, so a re-install does not need the original order.

## 6d. Signing out

```kotlin
authRepo.logout()
```

`logout()` saves `Auth.Unauthenticated` and clears every cached response in one step, so there is nothing else to call. That second half matters: cached reads are keyed by endpoint, not by customer, so a sign-out that left them in place would leave one customer's eSIMs and orders readable by the next person to sign in on that device.

The SDK applies the same rule to every other way a session can end or change. The cache is emptied when `sessionManager.getAuthState()` reports a different customer id than the one its entries were stored for, or no customer: after a rejected token renewal, a `TokenRefresher` that refuses the session, a rejected `loginWithRefreshToken`, a successful `deleteProfile()`, a sign-in as someone else, or a change made by your own `SessionManager`.

`EsimplifiedSdk.clearAllCaches()` does the cache half on its own, for when you want a clean slate without ending the session.

---

## 7. Error handling

### Plain reads and `…Result` reads

Every cached read comes in two forms. Both make the same request and share the same cache. They differ only in how a failure reaches you.

| Variant | Behaviour |
|---|---|
| `getX(...)`, the plain read | Returns the newest data. If the refresh fails and a cached copy exists, returns the cached copy. Throws an `SdkError` only when there is no data at all |
| `getXResult(...)` | Never throws for a failed request. Returns `RepositoryResult<T>`: the `value`, `isStale` when the value came from an expired cache entry, and the `failure` that caused it |

A plain read only ever throws an `SdkError`. A failure that is not already one is wrapped in `SdkError.Unknown`. A plain list read with no cached copy throws when the refresh fails; an empty list the server actually returned is returned as it is, and a cached empty list is returned when the refresh fails, like any other cached copy.

These plain reads return `null` or an empty value in 4.x and throw in 5.0.0 when there is no data: `fetchTerms`, `fetchPrivacy`, `fetchFaqs` (all three now return a non-null `ContentDocument`), `fetchLocalization`, `fetchPromos`, `fetchDestinationFaqs` and `getPackagesPage`. Their `…Result` twins still never throw.

Use the `…Result` form when a screen should show what it has together with an error:

```kotlin
val result = esimRepo.getEsimsResult()
render(result.value)
if (result.isStale && result.isOffline) showOfflineBanner()
```

### SdkError

`SdkError`, in `io.esimplified.sdk.network`, is a sealed subclass of `IOException`. These six cases are the whole hierarchy:

| Case | Constructor | Meaning |
|---|---|---|
| `ApiError` | `ApiError(statusCode: Int, message: String, apiCode: String? = null)` | Server rejected the request. `message` is the backend's own text verbatim, safe to show a customer. `apiCode` is the body's machine-readable `code`, when the API sent one |
| `AuthenticationRequired` | `AuthenticationRequired()` | No valid session. The SDK has already cleared it |
| `NoInternetConnection` | `NoInternetConnection()` | Host unreachable or connection refused |
| `DecodingError` | `DecodingError(cause: Throwable)` | Response did not match the model. `message` is always the generic `SdkError.GENERIC_FAILURE_MESSAGE`; `cause` names the field that broke |
| `InvalidURL` | `InvalidURL(url: String)` | Malformed URL |
| `Unknown` | `Unknown(cause: Throwable)` | Anything else |

`SdkError.isOffline` is shorthand for `this is NoInternetConnection`.

`SdkError.apiCode` is the `code` field of the error body (`{"code": "invalid_code", "detail": "…"}`), `null` on every case but `ApiError` and whenever the API did not send one. `hasApiCode(ApiErrorCode)` compares it against the known codes:

| `ApiErrorCode` | Wire value | Sent by |
|---|---|---|
| `INVALID_CODE` | `invalid_code` | Email or phone verification: the code is wrong |
| `CODE_EXPIRED` | `code_expired` | Email verification: a fresh code has already been emailed |
| `PHONE_ALREADY_VERIFIED` | `phone_already_verified` | Phone verification: the number is verified on another account |
| `NO_PENDING_VERIFICATION` | `no_pending_verification` | Phone verification: the code expired, send a new one |
| `TOO_MANY_REQUESTS` | `too_many_requests` | Phone verification: rate limited |
| `PROVIDER_ERROR` | `provider_error` | Phone verification: the SMS or WhatsApp provider failed |
| `PHONE_VERIFICATION_REQUIRED` | `phone_verification_required` | Any guarded customer call: verify the phone, then retry |
| `EMAIL_NOT_VERIFIED` | `email_not_verified` | Login: the email address was never verified; a fresh code has been emailed |
| `GIFT_CARD_PIN_REQUIRED` | `gift_card_pin_required` | Gift card: the body had no PIN (400) |
| `GIFT_CARD_INVALID` | `gift_card_invalid` | Gift card: InComm does not recognise the PIN (400) |
| `GIFT_CARD_ALREADY_REDEEMED` | `gift_card_already_redeemed` | Gift card: the card has been spent (400) |
| `GIFT_CARD_NOT_ACTIVE` | `gift_card_not_active` | Gift card: the card was never activated at the till (400) |
| `GIFT_CARD_UNUSABLE` | `gift_card_unusable` | Gift card: InComm refuses the card for another reason (400) |
| `GIFT_CARD_PRODUCT_NOT_FOUND` | `gift_card_product_not_found` | Gift card: the card maps to no package on this tenant (400) |
| `GIFT_CARD_NOT_AVAILABLE` | `gift_card_not_available` | Gift card: the tenant has no gift cards (404) |
| `GIFT_CARD_IN_PROGRESS` | `gift_card_in_progress` | Gift card: a redemption of this PIN is already running, try again shortly (409) |
| `GIFT_CARD_UNAVAILABLE` | `gift_card_unavailable` | Gift card: InComm is unreachable, try again shortly (503) |

On a rejected login the token endpoint's OAuth `error` (`invalid_grant`, `email_not_verified`) is carried as `apiCode` when the body has no `code`. `SdkError.isEmailNotVerified` is true for `email_not_verified`, and for `invalid_grant` whose description contains "not verified" (case-insensitive) — the backend sends that today and re-emails the verification code; a plain wrong password (`invalid_grant`, "Invalid credentials") is false.

A `403` whose body carries a `code` (for example `phone_verification_required` or `redemption_blocked`) is a business rule, not a session problem: the interceptor hands it straight to the caller after one request, with no token refresh and no retry, because the server may count a replay against the customer. A `401`, or a `403` with no `code`, keeps the refresh-and-retry behaviour described in [section 5](#5-keeping-the-customer-signed-in).

### Where each failure comes from

| Failure | Raised by | Meaning |
|---|---|---|
| `SdkError.ApiError` | Any repository call the server rejects | `statusCode` is the HTTP status. `message` is the backend's text. `apiCode` is the body's `code`, when it has one |
| `SdkError.ApiError` with the payment `type` as `apiCode` | `PaymentsRepository.getPaymentIntent`, and so `payWithStoredPaymentMethod` and `startSmartPayPayment` | Payment rejected. When the error body carries a `type`, `apiCode` is that `type` (for example `"VALIDATION_ERROR"` for a bad request) and `message` is the body's `message`, else its `detail` |
| `SdkError.ApiError` | `LoyaltyRepository`'s Mokafaa methods | Backend error, `message` verbatim. Branch on `statusCode` (400 / 401 / 503) |
| `SdkError.AuthenticationRequired` | `AuthRepository.loginWithRefreshToken`, when the token is rejected with HTTP 400, 401 or 403 | The session has been cleared. Send the customer to sign-in. Any other failure keeps the session and is an `ApiError`, `NoInternetConnection`, `DecodingError` or `Unknown` |
| `SdkError.AuthenticationRequired` | Any authenticated call whose token renewal is rejected, or whose [`TokenRefresher`](#renewing-tokens-through-your-own-backend) refuses the session or returns an empty access token | `SessionManager.onAuthenticationFailed()` has run. Send the customer to sign-in |
| `SecureStorageInitException(cause: Throwable)`, in `io.esimplified.sdk.auth` | `EsimplifiedSdk.initialize()`, with the default storage | The Android Keystore could not be opened, even after a wipe and one retry. The SDK refuses to fall back to plaintext and is not initialized — call `initialize` again with your own `storageProvider` |

`VouchersRepository`'s methods (`redeemVoucher`, `previewGiftCard`, `redeemGiftCard`) return their response directly and throw an `SdkError` on failure, like every other repository call.

Every API rejection a repository raises is an `SdkError.ApiError` whose `message` is the backend's error text, parsed out of the response body and carried verbatim. When the answer is an HTML page (from a gateway or a firewall, not the backend), `message` is the HTTP status text or the SDK's own fallback text, never the page. Every other `SdkError` means the SDK itself failed and its message belongs in your logs, not on screen. Branch on the type rather than on the message:

```kotlin
val text = when (error) {
    is SdkError.ApiError -> error.message
    else -> getString(R.string.generic_error)
}
```

The 4.x names of these errors, and what replaced each one, are listed in [MIGRATION.md](MIGRATION.md).

---

## 8. Caching

Every list and detail read is served through an in-process cache keyed by call and arguments. Two optional arguments appear on those methods. Every row in [Repository reference](#9-repository-reference) spells them out in place; what they mean is here:

| Parameter | Default | Meaning |
|-----------|---------|---------|
| `forceRefresh: Boolean` | `false` (`true` on `getLoyaltyBalance` and `getLoyaltyBalanceResult`) | Skip the cache and go to the network |
| `cacheTTL: Duration` | the repository's own constant, e.g. `EsimRepository.ESIM_LIST_TTL` | How long this read stays fresh |

Cache control:

- `EsimplifiedSdk.clearAllCaches()` — drop everything. `AuthRepository.logout()` already does this for you, and the SDK does it whenever the session ends or changes customer (see [Signing out](#6d-signing-out)).
- `repository.invalidateCache()` — `suspend`, on every cached repository; drops just that repository's entries.
- `SdkConfig(enableCaching = false)` — gives every entry a zero TTL, so every read goes to the network. Per-call `cacheTTL` arguments still apply when caching is on.

The cache lives in memory for the life of the process. Nothing is written to disk, so a cold start always goes to the network. Up to 4.x the SDK also kept an OkHttp HTTP cache in `cacheDir/esimplified_http_cache`; 5.0.0 has no HTTP cache and deletes that folder the first time a repository is used.

How a failure reaches you is the same for every cached read. The plain read gives you the newest data, or the cached copy if the refresh fails, and throws an `SdkError` only when there is no data. The `…Result` twin never throws: it gives you `value`, `isStale` and `failure`. See [Error handling](#7-error-handling).

### Every `…Result` twin

One row per `…Result` method in the SDK. They take the same arguments as the method they wrap. Eight of them return a **nullable** inner type where the plain method returns non-null — that is the case where nothing was ever cached and the refresh failed, so read those rows carefully.

| Repository | Result method | Plain method | Returns |
|---|---|---|---|
| `CountryRepository` | `getCountriesResult` | `getCountries` | `RepositoryResult<List<Country>>` |
| `CountryRepository` | `getPopularCountriesResult` | `getPopularCountries` | `RepositoryResult<List<Country>>` |
| `EsimRepository` | `getEsimsResult` | `getEsims` | `RepositoryResult<List<AssignedEsim>>` |
| `EsimRepository` | `getActiveEsimsResult` | `getActiveEsims` | `RepositoryResult<List<AssignedEsim>>` |
| `EsimRepository` | `getArchivedEsimsResult` | `getArchivedEsims` | `RepositoryResult<List<AssignedEsim>>` |
| `EsimRepository` | `getEsimByIccidResult` | `getEsimByIccid` | `RepositoryResult<AssignedEsim?>` |
| `FaqAndSupportRepository` | `fetchDestinationFaqsResult` | `fetchDestinationFaqs` | `RepositoryResult<List<Faq>>` |
| `FaqAndSupportRepository` | `fetchTermsResult` | `fetchTerms` | `RepositoryResult<ContentDocument?>` |
| `FaqAndSupportRepository` | `fetchPrivacyResult` | `fetchPrivacy` | `RepositoryResult<ContentDocument?>` |
| `FaqAndSupportRepository` | `fetchFaqsResult` | `fetchFaqs` | `RepositoryResult<ContentDocument?>` |
| `LocalizationRepository` | `fetchLocalizationResult` | `fetchLocalization` | `RepositoryResult<Localization>` |
| `LoyaltyRepository` | `getLoyaltyBalanceResult` | `getLoyaltyBalance` | `RepositoryResult<KredsLoyaltyBalanceResponse?>` |
| `MarketingRepository` | `fetchPromosResult` | `fetchPromos` | `RepositoryResult<List<Promo>>` |
| `OrdersRepository` | `getOrderHistoryResult` | `getOrderHistory` | `RepositoryResult<List<OrderHistoryItem>>` |
| `OrdersRepository` | `getOrderDetailsResult` | `getOrderDetails` | `RepositoryResult<OrderDetail?>` |
| `OrdersRepository` | `getOrdersPageResult` | `getOrdersPage` | `RepositoryResult<OrdersPage>` |
| `PackagesRepository` | `getTopUpPackagesResult` | `getTopUpPackages` | `RepositoryResult<List<PackagePlan>>` |
| `PackagesRepository` | `getPackagesPageResult` | `getPackagesPage` | `RepositoryResult<PackagesPage>` |
| `PackagesRepository` | `checkStockResult` | `checkStock` | `RepositoryResult<CheckStockResponse?>` |
| `StoreReviewRepository` | `fetchStoreReviewResult` | `fetchStoreReview` | `RepositoryResult<RatingApiResponse?>` |
| `ThemeRepository` | `fetchPageThemeResult` | `fetchPageTheme` | `RepositoryResult<ThemePage?>` |
| `ThemeRepository` | `fetchDestinationThemeResult` | `fetchDestinationTheme` | `RepositoryResult<ThemeDestination?>` |

Where the inner type is not nullable, a failed read with nothing cached gives an empty value: an empty list, `Localization()`, `OrdersPage()` or `PackagesPage()`, with `failure` set. A cached empty list served after a failed refresh has `isStale = true`; an empty list with nothing cached has `isStale = false`.

The twins that have a default body on the interface follow the same rule: the default calls the plain read and reports a failure as `failure`, with an empty list, `null` or `PackagesPage()` as the value. It never throws, so a fake that implements only the plain read still gets a twin that keeps the contract.

`RepositoryResult` itself is in [Supporting types](#repositoryresult).

---

## 9. Repository reference

One row per method, and every method appears exactly once — count the rows and
you have counted the API. The `Parameters` column carries the whole parameter
list: every parameter's name, type and default, in declaration order, written as
Kotlin. Nothing is elided, so a row tells you exactly what you may pass and what
you may leave out. That includes `forceRefresh` and `cacheTTL` on every cached
read — what those two mean is explained once under [Caching](#8-caching).

Defaults are shown as the source writes them, so a default that is a named
constant appears as that constant (`cacheTTL: Duration = FAQS_TTL`,
`limit: Int = ORDERS_PAGE_LIMIT`) rather than the value behind it; the
Description column gives the value where it is worth knowing. A test in the
SDK's own suite compares this column against the interface declarations, so a
parameter that is added, reordered or given a different default fails the build
until this table says so too.

The `…Result` twins are not repeated here. Each takes the same arguments as the
method it wraps and they are listed [there](#every-result-twin).

All repository functions are `suspend` unless noted. Read each repository from
its property on `EsimplifiedSdk` (see [Repositories](#repositories)):

```kotlin
val authRepo: AuthRepository = EsimplifiedSdk.authRepository
```

With the [Koin add-on](#koin-add-on-optional), inject the interface instead:
`get<AuthRepository>()` inside a Koin component or module,
`by inject<AuthRepository>()` in an `Activity` or `Fragment` that implements
`KoinComponent`, or `koinInject<AuthRepository>()` inside a `@Composable` (that
one needs `koin-androidx-compose`).

---

### AuthRepository

#### Login & Registration

| Function | Parameters | Returns | Description |
|----------|-----------|---------|-------------|
| `login` | `email: String, password: String` | `GetTokenResponse` | Email/password login. Saves the session. `user` is always set on the returned response |
| `loginWithRefreshToken` | `refreshToken: String` | `Customer` | Login using a stored refresh token. A rejected token (HTTP 400, 401 or 403) clears the session and throws `SdkError.AuthenticationRequired`. Any other failure keeps the session and throws the matching `SdkError` |
| `signInWithGoogle` | `email: String, firstName: String, lastName: String, fullName: String, phoneNumber: String, providerAccountId: String, idToken: String` | `GetTokenResponse` | Google OAuth sign-in. Saves the session. `user` is always set; `newUser` is `true` when this sign-in created the account |
| `register` | `email: String, password: String, firstName: String, lastName: String, phoneNumber: String, marketingConsent: Boolean?, referredBy: String? = null, loyaltyElection: String? = null` | `ProfileResponse` | Create new account |

#### Password Management

| Function | Parameters | Returns | Description |
|----------|-----------|---------|-------------|
| `forgotPassword` | `email: String` | `CustomerForgetPasswordResponse` | Send password reset email |
| `changePassword` | `currentPassword: String, newPassword: String` | `ChangePasswordResponse` | Change password (authenticated) |
| `resetPassword` | `email: String, token: String, newPassword: String` | `ChangePasswordResponse` | Reset password with token |

#### Email, Account & Session

| Function | Parameters | Returns | Description |
|----------|-----------|---------|-------------|
| `verifyEmail` | `email: String, token: String? = null, orderUUID: String? = null, code: String? = null` | `VerifyEmailResponse` | Verify an email address with the link token or the emailed 6-digit `code`. Only the values you pass are sent. `newlyVerified` carries the backend's `newly_verified` flag when it sends one |
| `deleteProfile` | — | `DeleteProfileResponse` | Delete user account. On success the SDK empties its cache; call `logout()` to end the session |
| `logout` | — | `Unit` | End the session and drop every cached read, so the next customer on the device is not served the previous one's data |

Reading and updating the customer's profile is on [UserRepository](#userrepository).

---

### CountryRepository

| Function | Parameters | Returns | Description |
|----------|-----------|---------|-------------|
| `getCountries` | `forceRefresh: Boolean = false, cacheTTL: Duration = COUNTRIES_TTL` | `List<Country>` | Get all available countries |
| `getPopularCountries` | `forceRefresh: Boolean = false, cacheTTL: Duration = COUNTRIES_TTL` | `List<Country>` | The tenant's popular destinations (`region=Popular&limit=1000`), in the server's order |
| `search` | `query: String` | `List<Country>` | Search countries by name/code (never cached) |
| `invalidateCache` | — | `Unit` | Drop this repository's cached entries |

Cached: `getCountries`, `getPopularCountries` (`COUNTRIES_TTL` = 24 h). `…Result` twins: `getCountriesResult`, `getPopularCountriesResult`.

The customer's location by IP is `UserRepository.getUserLocation()`.

---

### PackagesRepository

| Function | Parameters | Returns | Description |
|----------|-----------|---------|-------------|
| `getPackagesPage` | `destination: Destination, forceRefresh: Boolean = false, cacheTTL: Duration = PACKAGES_TTL, promoCode: String? = null` | `PackagesPage` | eSIM packages for a destination, with the total count and the page's promo code. Read `.packages` for the list. `promoCode` sends `promo_code` so the API prices them under that code; blank counts as absent |
| `getTopUpPackages` | `iccid: String, forceRefresh: Boolean = false, cacheTTL: Duration = PACKAGES_TTL` | `List<PackagePlan>` | Get top-up packages for an existing eSIM |
| `checkStock` | `packageTypeId: Int, forceRefresh: Boolean = false, cacheTTL: Duration = PACKAGES_TTL` | `CheckStockResponse` | Check package availability |
| `invalidateCache` | — | `Unit` | Drop this repository's cached entries |

All cached (`PACKAGES_TTL` = 1 h). `…Result` twins: `getPackagesPageResult`, `getTopUpPackagesResult`, `checkStockResult`. A read with a `promoCode` has its own cache entry, separate from the plain read for the same destination.

```kotlin
val plans = packagesRepo.getPackagesPage(Destination(code = "ZA")).packages
```

`getPackageRating()` moved to `StoreReviewRepository.fetchStoreReview()` in 2.0.

---

### EsimRepository

| Function | Parameters | Returns | Description |
|----------|-----------|---------|-------------|
| `getEsims` | `showLegacy: Boolean? = null, isPrimary: Boolean? = null, forceRefresh: Boolean = false, cacheTTL: Duration = ESIM_LIST_TTL, includeBase64QrCode: Boolean = false` | `List<AssignedEsim>` | Get all user's eSIMs. See **`showLegacy` has three cases** below |
| `getActiveEsims` | `showLegacy: Boolean? = null, isPrimary: Boolean? = null, forceRefresh: Boolean = false, cacheTTL: Duration = ESIM_LIST_TTL, includeBase64QrCode: Boolean = false` | `List<AssignedEsim>` | Non-archived eSIMs only. See **`showLegacy` has three cases** below |
| `getArchivedEsims` | `showLegacy: Boolean? = null, isPrimary: Boolean? = null, forceRefresh: Boolean = false, cacheTTL: Duration = ESIM_LIST_TTL, includeBase64QrCode: Boolean = false` | `List<AssignedEsim>` | Archived eSIMs only. See **`showLegacy` has three cases** below |
| `getEsimByIccid` | `iccid: String, forceRefresh: Boolean = false, cacheTTL: Duration = ESIM_DETAILS_TTL, includeBase64QrCode: Boolean = false` | `AssignedEsim` | Get one eSIM from `customer/esims/{iccid}/details/` |
| `updateEsim` | `iccid: String, name: String? = null, isAutoTopUp: Boolean? = null, isArchived: Boolean? = null, isPrimary: Boolean? = null` | `Unit` | Update eSIM settings. Sends a JSON body with only the fields given, so a rename leaves `is_primary`, `archived` and `auto_top_up` untouched (a form body reset them). Set the primary eSIM with `updateEsim(iccid, isPrimary = true)`. **Throws if the server rejects the write** — on a non-2xx response. Any 2xx is a success, whatever language the success message is in, matching the iOS SDK |
| `invalidateCache` | — | `Unit` | Drop this repository's cached entries |

Cached: `ESIM_LIST_TTL` = 24 h for lists, `ESIM_DETAILS_TTL` = 5 min for details. `…Result` twins: `getEsimsResult`, `getActiveEsimsResult`, `getArchivedEsimsResult`, `getEsimByIccidResult`.

**`showLegacy` has three cases, not two.** `null` is not the same as `false`, which is why the parameter is `Boolean?` on every list read:

| You pass | The request carries | The API returns |
|---|---|---|
| left out, or `null` | no `show_legacy` parameter at all | all **universal** eSIMs, for tenants that `use_universal` |
| set to `false` | `show_legacy=false` | just universal eSIMs |
| set to `true` | `show_legacy=true` | **all** eSIMs, universal and legacy |

Leaving the parameter out lets the API decide by tenant; `false` states the choice; `true` widens the list. The three are cached separately, so a list fetched under one never satisfies a read asking for another.

`includeBase64QrCode = true` asks the API to embed the QR image, populating `AssignedEsim.qrCodeImageBase64` alongside `smDpAddress` and `activationCode`. `AssignedEsim.canInstallDirectly` reports whether those are enough to install without an order lookup. Lists are requested newest-first (`order_by=-assigned_date`), capped at 1000.

---

### OrdersRepository

| Function | Parameters | Returns | Description |
|----------|-----------|---------|-------------|
| `getOrderHistory` | `withLoyaltyPoints: Boolean = false, forceRefresh: Boolean = false, cacheTTL: Duration = ORDERS_LIST_TTL` | `List<OrderHistoryItem>` | Past orders. `withLoyaltyPoints = true` asks the API for the points earned and spent on each |
| `getOrderDetails` | `orderUuid: String, forceRefresh: Boolean = false, cacheTTL: Duration = ORDER_DETAIL_TTL` | `OrderDetail` | Get detailed order info |
| `getOrdersPage` | `limit: Int = ORDERS_PAGE_LIMIT, offset: Int = 0, withLoyaltyPoints: Boolean = false, forceRefresh: Boolean = false, cacheTTL: Duration = ORDERS_LIST_TTL` | `OrdersPage` | Paged order read. `OrdersRepository.ORDERS_PAGE_LIMIT` is 100 |
| `getOrderInvoice` | `orderUuid: String` | `ByteArray` | Download the order's PDF invoice bytes |
| `awaitSettlement` | `orderUuid: String, interval: Duration = SETTLEMENT_INTERVAL, timeout: Duration = SETTLEMENT_TIMEOUT` | `OrderSettlement` | Poll every `interval` for up to `timeout` until the order is fulfilled, has failed, or the wait runs out. See [OrderSettlement](#ordersettlement) |
| `trackOrder` | `orderUuid: String` | `Unit` | Mark the order's conversion as tracked. Throws an `SdkError` when the call fails |
| `invalidateCache` | — | `Unit` | Drop this repository's cached entries |

Cached: `ORDERS_LIST_TTL` = 10 min, `ORDER_DETAIL_TTL` = 5 min. `SETTLEMENT_INTERVAL` = 3 s, `SETTLEMENT_TIMEOUT` = 120 s. `…Result` twins: `getOrderHistoryResult`, `getOrderDetailsResult`, `getOrdersPageResult`.

`getOrderDetails` retries an order still in `pending` status up to 5 times, one second apart, before returning it.

`awaitSettlement` throws `IllegalArgumentException` when `interval` is zero or negative. That is a programming error, and the one case where a repository method throws something other than an `SdkError`.

`awaitSettlement` has a default body that polls `getOrderDetailsResult` against a real-time deadline. A test fake that never settles will spin for the real timeout under `runTest`; override it in the fake or pass a short `timeout`. The shipped implementation reads the same `api/v2/customer/orders/{uuid}` endpoint decoded into a light status shape, reads the full order and caches it under `ORDER_DETAIL_TTL` only once it is fulfilled, and bounds each request by the time remaining, never below one `interval`, so the call returns in about `timeout` plus two intervals at most (a probe at the floor can be followed by a detail fetch at the floor).

---

### PaymentsRepository

| Function | Parameters | Returns | Description |
|----------|-----------|---------|-------------|
| `getPaymentIntent` | `request: PaymentRequest` | `PaymentResponse` | Create Stripe payment intent |
| `getPaymentMethods` | `discountCode: String? = null` | `List<SavedPaymentMethod>` | The customer's saved cards, from `GET /customer/payment-methods/`. With `discountCode`, adds `discount_code` and returns only the cards eligible for that code; blank counts as absent. Empty when none |
| `deletePaymentMethod` | `paymentMethodId: String` | `DeletePaymentMethodResponse` | `DELETE /customer/payment-methods/{id}/`. Returns the backend's confirmation (`detail`, `"Payment method removed."`; an empty `204` gives one with no message); any other status throws `SdkError.ApiError` with that status and the backend's message |
| `createPaymentMethodSetupIntent` | — | `PaymentMethodSetupIntent` | `POST /customer/payment-methods/setup-intent/` with no body. A Stripe SetupIntent for collecting a new card without charging it |
| `verifyPaymentMethod` | `paymentMethodId: String, discountCode: String` | `SavedPaymentMethod` | `POST /customer/payment-methods/verify/` with `payment_method_id` and `discount_code`. Returns the card when it is eligible. Throws `SdkError.ApiError` with `statusCode` `400` and the backend's `detail` as `message` when the card is not eligible, and `404` when the card is not the customer's |
| `payWithStoredPaymentMethod` | `paymentMethodId: String, transactionType: TransactionType, packageTypeId: Int, iccid: String? = null, discountCode: String? = null` | `PaymentResponse` | Charge a saved card for a purchase; no Stripe sheet. Sends `stored_payment_method` and no `auto_top_up` / `save_payment_method`; `discountCode` adds `discount_code`. `iccid` only with `TransactionType.TOP_UP` |
| `startSmartPayPayment` | `transactionType: TransactionType, packageTypeId: Int, iccid: String? = null, loyaltyPointsAmount: Double? = null, redirectUrl: String` | `PaymentResponse` | Start a SmartPay (Bank Muscat) hosted checkout. Sends `payment_method = "smartpay"`, `auto_top_up = false` and `redirect_url`. Open `transaction.uri` in a Custom Tab, then call `OrdersRepository.awaitSettlement` with the order UUID from the return link `https://<tenant host>/order/<n>?id=<uuid>`. `iccid` only with `TransactionType.TOP_UP` |

`TransactionType` is an enum in `io.esimplified.sdk.model`: `BUY` (`"buy"`) or `TOP_UP` (`"top-up"`). See [TransactionType](#transactiontype-enum).

A rejected payment throws `SdkError.ApiError`. When the error body carries a payment `type`, that `type` is the `apiCode`. See [Error handling](#where-each-failure-comes-from).

**SavedPaymentMethod:** `paymentMethodId`, `cardBrand` (as the backend sends it, e.g. `"visa"`), `cardLast4`, `cardExpMonth: Int?`, `cardExpYear: Int?`.

**PaymentMethodSetupIntent:** `clientSecret` (`client_secret`, for Stripe's card sheet; required, so a response without it fails to decode), `customerId: String?` (`customer_id`), `publishableKey: String?` (`publishable_key`, null on a backend that does not send it).

**VerifyPaymentMethodRequest:** `paymentMethodId` (`payment_method_id`), `discountCode` (`discount_code`). Built internally by `verifyPaymentMethod` — you pass the two strings.

**PaymentRequest:**

```kotlin
PaymentRequest(
    type: String,                        // PaymentRequest.Type.BUY or .TOP_UP
    iccid: String? = null,               // required for a top-up
    customer: CustomerDetails,
    packageTypeId: Int,
    paymentMethod: String,               // PaymentRequest.Method.STRIPE_INTENT or .STRIPE_CHECKOUT
    autoTopUp: Boolean? = null,
    savePaymentMethod: Boolean? = null,
    loyaltyPointsAmount: Double? = null,
    loyaltyProvider: String? = null,     // LoyaltyProvider.KREDS or .MOKAFAA
    loyaltyPointsToUse: Int? = null,
    couponId: String? = null,
    storedPaymentMethod: String? = null, // a saved card's paymentMethodId; serialised only when set
    redirectUrl: String? = null,         // where SmartPay returns the customer; serialised only when set
    discountCode: String? = null,        // a partner discount code such as EXAMPLE10; serialised only when set
)
```

---

### PromoCodeRepository

| Function | Parameters | Returns | Description |
|----------|-----------|---------|-------------|
| `addPromoCode` | `code: String` | `CheckoutCouponResponse` | Apply promo code |
| `getPromoCode` | — | `CheckoutCouponResponse` | Get current promo code |
| `removePromoCode` | — | `CheckoutCouponResponse` | Remove promo code |

---

### LoyaltyRepository

| Function | Parameters | Returns | Description |
|----------|-----------|---------|-------------|
| `getLoyaltyBalance` | `forceRefresh: Boolean = true, cacheTTL: Duration = KREDS_BALANCE_TTL` | `KredsLoyaltyBalanceResponse` | Get Kreds points balance. Note `forceRefresh` defaults to `true` |
| `getLoyaltyBalanceResult` | `forceRefresh: Boolean = true, cacheTTL: Duration = KREDS_BALANCE_TTL` | `RepositoryResult<KredsLoyaltyBalanceResponse?>` | The same read, reported rather than thrown. See the note below |
| `getKredsQuote` | `packageTypeId: Int, loyaltyPointsAmount: Double` | `KredsQuoteResponse` | Get pricing quote with Kreds |
| `getMokafaaQuote` | `packageTypeId: Int, loyaltyPointsToUse: Int` | `KredsQuoteResponse` | Get pricing quote with Mokafaa points |
| `initiateMokafaaOtp` | `purpose: MokafaaOtpPurpose, platform: String = MokafaaOtpInitiateRequest.Platform.ANDROID` | `MokafaaOtpInitiateResponse` | Start a Mokafaa OTP session. `purpose` is `MokafaaOtpPurpose.ENROLLMENT` or `MokafaaOtpPurpose.CHECKOUT`; countdown should be driven by `expiresAt`. `Platform.ANDROID` is `"android"` |
| `validateMokafaaOtp` | `sessionId: String, otp: String, points: Int? = null, packageTypeId: Int? = null` | `MokafaaOtpValidateResponse` | Validate the SMS OTP; `points` required for checkout, omitted for enrollment |
| `invalidateCache` | — | `Unit` | Drop this repository's cached entries |

Mokafaa methods throw `SdkError.ApiError` on HTTP errors — `message` is the backend error verbatim, `statusCode` lets callers branch on 400/401/503.

**`getLoyaltyBalance` vs `getLoyaltyBalanceResult`** — both perform the identical cached read; they differ only in how a failure reaches you.

`getLoyaltyBalanceResult` is the underlying call. It never throws for a network or backend failure: it returns a `RepositoryResult` whose `value` is the balance, and on failure falls back to the expired cache entry with `isStale = true` and `failure` set to the `SdkError`. If nothing was ever cached, `value` is `null` — which is why the result type is `KredsLoyaltyBalanceResponse?` rather than non-null.

`getLoyaltyBalance` calls it and unwraps. A non-null value is returned as-is; if `value` is `null` it throws the recorded `SdkError`, so it always hands back a non-null balance or throws.

Use `getLoyaltyBalanceResult` when you want to render a last-known balance while offline and flag it as stale; use `getLoyaltyBalance` when a balance you cannot obtain should be an error path.

```kotlin
val result = loyaltyRepo.getLoyaltyBalanceResult(forceRefresh = false)
val balance = result.value            // null only if nothing cached and the refresh failed
if (result.isStale) showStaleBadge()  // served from an expired entry
if (result.isOffline) showOfflineHint()
```

---

### ThemeRepository

| Function | Parameters | Returns | Description |
|----------|-----------|---------|-------------|
| `fetchPageTheme` | `page: String, forceRefresh: Boolean = false, cacheTTL: Duration = THEME_TTL` | `ThemePage?` | Theme for a named page; `null` if the API has none |
| `fetchDestinationTheme` | `countryCode: String, forceRefresh: Boolean = false, cacheTTL: Duration = THEME_TTL` | `ThemeDestination?` | Theme for a destination, matched case-insensitively |
| `invalidateCache` | — | `Unit` | Drop this repository's cached entries |

Cached (`THEME_TTL` = 1 h). `…Result` twins: `fetchPageThemeResult`, `fetchDestinationThemeResult`.

---

### FaqAndSupportRepository

| Function | Parameters | Returns | Description |
|----------|-----------|---------|-------------|
| `fetchDestinationFaqs` | `countryNameSlug: String, forceRefresh: Boolean = false, cacheTTL: Duration = FAQS_TTL` | `List<Faq>` | FAQs for a destination slug |
| `fetchTerms` | `language: String, forceRefresh: Boolean = false, cacheTTL: Duration = FAQS_TTL` | `ContentDocument` | Terms of service as a structured document |
| `fetchPrivacy` | `language: String, forceRefresh: Boolean = false, cacheTTL: Duration = FAQS_TTL` | `ContentDocument` | Privacy policy as a structured document |
| `fetchFaqs` | `language: String, forceRefresh: Boolean = false, cacheTTL: Duration = FAQS_TTL` | `ContentDocument` | General FAQs as a structured document |
| `invalidateCache` | — | `Unit` | Drop this repository's cached entries |

Cached (`FAQS_TTL` = 24 h). `…Result` twins: `fetchDestinationFaqsResult`, `fetchTermsResult`, `fetchPrivacyResult`, `fetchFaqsResult`.

With nothing cached and a failed request, the four plain reads throw an `SdkError`. The `…Result` twins return `null` (or an empty list for `fetchDestinationFaqsResult`) with the failure.

The three content documents come back in the customer's language. `language` is **not** sent to the
server — it only keys the cache, so switching language does not serve you the previous language's
document. The language the server answers in comes from the `accept-language` header the SDK already
sends on every request: `Customer.preferredLanguage` once signed in, or whatever your
`customHeadersProvider` returns. See [Language and currency](#language-and-currency).

---

### MarketingRepository

| Function | Parameters | Returns | Description |
|----------|-----------|---------|-------------|
| `fetchPromos` | `language: String, forceRefresh: Boolean = false, cacheTTL: Duration = MARKETING_TTL` | `List<Promo>` | Marketing promos for the carousel, in display order |
| `invalidateCache` | — | `Unit` | Drop this repository's cached entries |

Cached (`MARKETING_TTL` = 1 h) — shorter than the content documents above, because promos change more
often than legal text. `…Result` twin: `fetchPromosResult`.

As with the content documents, `language` is **not** sent to the server — it only keys the cache, so
switching language does not serve you the previous language's carousel. The language the server
answers in comes from the `accept-language` header the SDK already sends on every request. See
[Language and currency](#language-and-currency).

A promo whose fields the API omits or nulls still decodes: every field but `slug` and `title` is
nullable, and those two fall back to an empty string. One incomplete promo therefore never empties the
carousel. When the network read fails and an expired entry is cached, the previous carousel comes back
flagged `isStale`. With nothing cached, `fetchPromos` throws an `SdkError` and `fetchPromosResult`
returns an empty list with the failure.

---

### LocalizationRepository

| Function | Parameters | Returns | Description |
|----------|-----------|---------|-------------|
| `fetchLocalization` | `include: LocalizationInclude? = null, forceRefresh: Boolean = false, cacheTTL: Duration = LOCALIZATION_TTL` | `Localization` | The tenant's supported currencies and languages; pass `include` to fetch one list only |
| `invalidateCache` | — | `Unit` | Drop this repository's cached entries |

Cached (`LOCALIZATION_TTL` = 1 h), one entry per `include`. `…Result` twin: `fetchLocalizationResult`.

The endpoint is public, so it works before sign-in. A list that was not requested comes back empty
and its default `null`. When the network read fails and an expired entry is cached, the previous
lists come back flagged `isStale`. With nothing cached, `fetchLocalization` throws an `SdkError` and
`fetchLocalizationResult` returns an empty `Localization` with the failure.

---

### StoreReviewRepository

| Function | Parameters | Returns | Description |
|----------|-----------|---------|-------------|
| `fetchStoreReview` | `forceRefresh: Boolean = false, cacheTTL: Duration = STORE_REVIEW_TTL` | `RatingApiResponse` | Store review summary, reviews and stats |
| `invalidateCache` | — | `Unit` | Drop this repository's cached entries |

Cached (`STORE_REVIEW_TTL` = 24 h). `…Result` twin: `fetchStoreReviewResult`.

---

### VisaRewardsRepository

| Function | Parameters | Returns | Description |
|----------|-----------|---------|-------------|
| `getIframe` | `isEU: Boolean` | `VisaRewardsIframeResponse` | Get Visa rewards iframe URL |
| `verify` | `token: String` | `VisaRewardsResponse` | Verify a Visa rewards token |
| `activate` | `token: String, rewardCode: String, iccid: String? = null` | `VisaRewardsResponse` | Redeem a Visa reward (`PATCH customer/promotions/validate/{token}`). Send `rewardCode` exactly as `verify` returned it; pass `iccid` only to put a global eSIM reward onto an eSIM the customer already owns |

---

### PhoneVerificationRepository

Customer-token calls. Both throw an `SdkError.ApiError` carrying the API's `code` (see [Error handling](#7-error-handling)).

| Function | Parameters | Returns | Description |
|----------|-----------|---------|-------------|
| `sendCode` | `phoneNumber: String, channel: PhoneOtpChannel` | `PhoneOtpSendResponse` | Send a 6-digit code to the number by SMS or WhatsApp. `404` means the tenant has phone verification off; `409` `phone_already_verified` means the number belongs to another account |
| `verifyCode` | `code: String` | `PhoneOtpVerifyResponse` | Verify the code (valid for 10 minutes). Re-fetch the customer afterwards so `phoneVerified` is fresh |

---

### VouchersRepository

Each method returns the response and throws an `SdkError` on failure.

| Function | Parameters | Returns | Description |
|----------|-----------|---------|-------------|
| `redeemVoucher` | `code: String` | `VoucherRedeemResponse` | Redeem a voucher code |
| `previewGiftCard` | `pin: String` | `GiftCardPreviewResponse` | Show the package a gift-card PIN unlocks, without spending the card. Read-only and repeatable |
| `redeemGiftCard` | `request: GiftCardRedeemRequest` | `GiftCardRedeemResponse` | Redeem a gift-card PIN. A signed-in customer sends only the `pin`; a guest also sends name, email and `marketingOptIn`. The result is `isRedeemed` (200, order created) or `awaitsEmailVerification` (201, order created, eSIM delivered after `AuthRepository.verifyEmail`). A 400 is InComm's verdict and carries a `gift_card_*` code; 404 means the tenant has no gift cards; 409 and 503 mean try again shortly |

```kotlin
try {
    val preview = EsimplifiedSdk.vouchersRepository.previewGiftCard(pin)
    showPackage(preview.giftCardPackage)
} catch (error: SdkError) {
    if (error.hasApiCode(ApiErrorCode.GIFT_CARD_INVALID)) showInvalidPin() else showError(error)
}
```

---

### NotificationRepository

| Function | Parameters | Returns | Description |
|----------|-----------|---------|-------------|
| `getSettings` | — | `List<NotificationSettings>` | Get notification preferences |
| `updateSettings` | `settings: List<NotificationSettings>` | `Unit` | Update notification preferences |

---

### UserRepository

The signed-in customer's profile, preferences and location.

| Function | Parameters | Returns | Description |
|----------|-----------|---------|-------------|
| `fetchProfile` | — | `Customer` | `GET api/v2/customer/` — the customer of record. Throws `SdkError.AuthenticationRequired` when no customer is signed in. Merges in the loyalty provider and enrolment from `customer/preferences/` and saves the customer to the session |
| `updateProfile` | `firstName: String? = null, lastName: String? = null, phoneNumber: String? = null, email: String? = null, password: String? = null` | `ProfileResponse` | Partial profile update, then re-fetch the customer. Sends only the fields you pass: `first_name`, `last_name`, `phone_number` (blank counts as absent), `new_email` (only when it differs from the stored email) and `password` (blank counts as absent). Throws `SdkError.ApiError` when the server rejects the update |
| `updatePreferences` | `preferredLanguage: String?, preferredCurrency: String?` | `Customer` | Update language/currency prefs, then re-fetch the customer |
| `getUserLocation` | — | `UserLocationResponse` | Get the customer's location by IP (never cached) |

`updateProfile` and `updatePreferences` call `fetchProfile()` after a successful write, so the `Customer` saved to the session is the server's. If that re-fetch fails, the SDK patches the session's customer with the values you sent instead, so an update never fails because the follow-up read did.

---

## 9b. Supporting types

Types you meet in signatures that are not models. Each is defined once; the first table says where the rest live.

### Defined elsewhere in this document

| Type | Defined in |
|---|---|
| `SdkEnvironment` | [Configuring and creating the SDK](#sdkenvironment) |
| `SdkLogger`, `SdkLogLevel` | [Configuring and creating the SDK](#sdklogger) |
| `TokenRefresher`, `RefreshedTokens` | [Renewing tokens through your own backend](#renewing-tokens-through-your-own-backend) |
| `SdkError` and its six cases | [Error handling](#7-error-handling) |
| `SecureStorageInitException` | [Error handling](#where-each-failure-comes-from) |
| `TransactionType`, `MokafaaOtpPurpose` | [Order and payment models](#transactiontype-enum), [Mokafaa models](#mokafaaotppurpose-enum) |
| `OrdersPage` | [Order and payment models](#orderspage) |
| `PackagesPage` | [Catalogue and eSIM models](#packagespage) |

### RepositoryResult

What every `…Result` method returns.

```kotlin
data class RepositoryResult<T>(
    val value: T,
    val isStale: Boolean = false,
    val failure: SdkError? = null,
) {
    val didFail: Boolean
    val isOffline: Boolean
}
```

| Property | Type | Meaning |
|---|---|---|
| `value` | `T` | The data. Present even when the call failed, if a stale cache could serve it |
| `isStale` | `Boolean` | `true` when `value` came from an expired cache rather than the network |
| `failure` | `SdkError?` | Why the network call failed, or `null` if it did not |
| `didFail` | `Boolean` | `failure != null` |
| `isOffline` | `Boolean` | `failure` is `SdkError.NoInternetConnection` |

### SessionManager

Implement this to control how auth state is managed in your app.

| Method | Parameters | Returns | Description |
|--------|-----------|---------|-------------|
| `isAuthenticated` | — | `Boolean` | Check if user is logged in |
| `getAccessToken` | — | `String` | Get current access token |
| `getRefreshToken` | — | `String` | Get current refresh token |
| `getAuthState` | — | `Auth` | Get full auth state |
| `save` | `auth: Auth` | `Unit` | Save auth state. Also called with the new tokens after every token renewal, including one done by a `TokenRefresher` |
| `onAuthenticationFailed` | — | `Unit` | Called once when a token renewal is rejected, when a `TokenRefresher` refuses the session or returns an empty access token, and when `loginWithRefreshToken` is rejected; defaults to saving `Auth.Unauthenticated` |

### SecureStorageProvider

Implement this to control where tokens are stored.

| Method | Parameters | Returns | Description |
|--------|-----------|---------|-------------|
| `secureSave` | `value: String, forKey: String` | `Unit` | Save encrypted value |
| `secureLoad` | `key: String, default: String` | `String` | Load encrypted value |
| `clearSecureStorage` | — | `Unit` | Clear all secure storage |
| `save` | `value: T, forKey: String` | `Unit` | Generic save (String, Boolean, Int, Long, Float) |
| `load` | `key: String, default: T` | `T` | Generic load |

### Auth

Sealed interface describing the session.

```kotlin
Auth.Unauthenticated          // No active session

Auth.Authenticated(
    user: Customer,            // User profile
    expires: LocalDateTime,    // Token expiry
    accessToken: String,       // OAuth access token
    refreshToken: String       // OAuth refresh token
)
```

`Auth.Authenticated.isExpired` is `true` once the token is within five minutes of `expires`. The SDK refreshes in that window, except for a token it issued through a renewal with a lifetime under 25 minutes: there it waits until a fifth of the lifetime is left.

A session your app starts itself with `sessionManager.save(Auth.Authenticated(...))` needs a non-empty `user.id`. The default `SessionManager` restores a session after a restart only when the access token and `user.id` are both stored.

---

## 9d. HTTP endpoints behind each method

Which request each repository method sends. Use it to match SDK calls to your API logs, firewall rules and the backend's own documentation.

<!-- endpoints:start -->

Generated from the SDK source by `scripts/endpoints.py`. Every path is relative to the base URL for your environment.
A method with no row here makes no request of its own.

### AuthRepository endpoints

| Method | Request |
|---|---|
| `login` | `POST /auth/token/` |
| `loginWithRefreshToken` | `POST /auth/token/` |
| `signInWithGoogle` | `POST /auth/token/` |
| `register` | `POST /api/v2/register/` |
| `forgotPassword` | `POST /api/v2/forgot-password/` |
| `changePassword` | `POST /api/v2/customer/reset-password/` |
| `resetPassword` | `POST /api/v2/customer/reset-password/` |
| `verifyEmail` | `POST /api/v2/verify-email/` |
| `deleteProfile` | `DELETE /api/v2/customer/delete/` |

### CountryRepository endpoints

| Method | Request |
|---|---|
| `getCountries` | `GET /api/v2/countries/?limit=300` |
| `getCountriesResult` | `GET /api/v2/countries/?limit=300` |
| `getPopularCountries` | `GET /api/v2/countries/` |
| `getPopularCountriesResult` | `GET /api/v2/countries/` |
| `search` | `GET /api/v2/search/` |

### EsimRepository endpoints

| Method | Request |
|---|---|
| `getEsims` | `GET /api/v2/customer/esims/` |
| `getEsimsResult` | `GET /api/v2/customer/esims/` |
| `getActiveEsims` | `GET /api/v2/customer/esims/` |
| `getActiveEsimsResult` | `GET /api/v2/customer/esims/` |
| `getArchivedEsims` | `GET /api/v2/customer/esims/` |
| `getArchivedEsimsResult` | `GET /api/v2/customer/esims/` |
| `getEsimByIccid` | `GET /api/v2/customer/esims/{iccid}/details/` |
| `getEsimByIccidResult` | `GET /api/v2/customer/esims/{iccid}/details/` |
| `updateEsim` | `PUT /api/v2/customer/esims/{iccid}/` |

### FaqAndSupportRepository endpoints

| Method | Request |
|---|---|
| `fetchDestinationFaqs` | `GET /api/v2/faqs/destinations/{country_name_slug}/` |
| `fetchDestinationFaqsResult` | `GET /api/v2/faqs/destinations/{country_name_slug}/` |
| `fetchTerms` | `GET /api/v2/terms/` |
| `fetchTermsResult` | `GET /api/v2/terms/` |
| `fetchPrivacy` | `GET /api/v2/privacy/` |
| `fetchPrivacyResult` | `GET /api/v2/privacy/` |
| `fetchFaqs` | `GET /api/v2/faqs/` |
| `fetchFaqsResult` | `GET /api/v2/faqs/` |

### LocalizationRepository endpoints

| Method | Request |
|---|---|
| `fetchLocalization` | `GET /api/v2/localization/` |
| `fetchLocalizationResult` | `GET /api/v2/localization/` |

### LoyaltyRepository endpoints

| Method | Request |
|---|---|
| `getLoyaltyBalance` | `GET /api/v2/customer/loyalty/` |
| `getLoyaltyBalanceResult` | `GET /api/v2/customer/loyalty/` |
| `getKredsQuote` | `POST /api/v2/payments/quote/` |
| `getMokafaaQuote` | `POST /api/v2/payments/quote/` |
| `initiateMokafaaOtp` | `POST /api/v2/loyalty/mokafaa/otp/initiate/` |
| `validateMokafaaOtp` | `POST /api/v2/loyalty/mokafaa/otp/validate/` |

### MarketingRepository endpoints

| Method | Request |
|---|---|
| `fetchPromos` | `GET /api/v2/marketing/` |
| `fetchPromosResult` | `GET /api/v2/marketing/` |

### NotificationRepository endpoints

| Method | Request |
|---|---|
| `getSettings` | `GET /api/v2/customer/notifications/` |
| `updateSettings` | `PATCH /api/v2/customer/notifications/` |

### OrdersRepository endpoints

| Method | Request |
|---|---|
| `getOrderHistory` | `GET /api/v2/customer/orders/` |
| `getOrderHistoryResult` | `GET /api/v2/customer/orders/` |
| `getOrdersPage` | `GET /api/v2/customer/orders/` |
| `getOrdersPageResult` | `GET /api/v2/customer/orders/` |
| `getOrderDetails` | `GET /api/v2/customer/orders/{order_uuid}` |
| `getOrderDetailsResult` | `GET /api/v2/customer/orders/{order_uuid}` |
| `awaitSettlement` | `GET /api/v2/customer/orders/{order_uuid}` |
| `getOrderInvoice` | `GET /api/v2/orders/{order_uuid}/invoice/` |
| `trackOrder` | `POST /api/v2/customer/orders/{order_uuid}` |

### PackagesRepository endpoints

| Method | Request |
|---|---|
| `getPackagesPage` | `GET /api/v2/packages/` |
| `getPackagesPageResult` | `GET /api/v2/packages/` |
| `getTopUpPackages` | `GET /api/v2/customer/esims/{iccid}/top-up/packages/` |
| `getTopUpPackagesResult` | `GET /api/v2/customer/esims/{iccid}/top-up/packages/` |
| `checkStock` | `GET /api/v2/check-stock/` |
| `checkStockResult` | `GET /api/v2/check-stock/` |

### PaymentsRepository endpoints

| Method | Request |
|---|---|
| `getPaymentIntent` | `POST /api/v2/payments/` |
| `getPaymentMethods` | `GET /api/v2/customer/payment-methods/` |
| `deletePaymentMethod` | `DELETE /api/v2/customer/payment-methods/{payment_method_id}/` |
| `createPaymentMethodSetupIntent` | `POST /api/v2/customer/payment-methods/setup-intent/` |
| `verifyPaymentMethod` | `POST /api/v2/customer/payment-methods/verify/` |
| `payWithStoredPaymentMethod` | `POST /api/v2/payments/` |
| `startSmartPayPayment` | `POST /api/v2/payments/` |

### PhoneVerificationRepository endpoints

| Method | Request |
|---|---|
| `sendCode` | `POST /api/v2/customer/phone/otp/` |
| `verifyCode` | `POST /api/v2/customer/phone/otp/verify/` |

### PromoCodeRepository endpoints

| Method | Request |
|---|---|
| `addPromoCode` | `POST /api/v2/customer/promotions/promo_code/` |
| `getPromoCode` | `GET /api/v2/customer/promotions/promo_code/` |
| `removePromoCode` | `DELETE /api/v2/customer/promotions/promo_code/` |

### StoreReviewRepository endpoints

| Method | Request |
|---|---|
| `fetchStoreReview` | `GET /api/v2/reviews/?type=store_review` |
| `fetchStoreReviewResult` | `GET /api/v2/reviews/?type=store_review` |

### ThemeRepository endpoints

| Method | Request |
|---|---|
| `fetchPageTheme` | `GET /api/v2/theme/` |
| `fetchPageThemeResult` | `GET /api/v2/theme/` |
| `fetchDestinationTheme` | `GET /api/v2/theme/` |
| `fetchDestinationThemeResult` | `GET /api/v2/theme/` |

### UserRepository endpoints

| Method | Request |
|---|---|
| `fetchProfile` | `GET /api/v2/customer/` |
| `updatePreferences` | `PATCH /api/v2/customer/preferences/` |
| `updateProfile` | `PATCH /api/v2/customer/edit/` |
| `getUserLocation` | `GET /api/v2/get_country/` |

### VisaRewardsRepository endpoints

| Method | Request |
|---|---|
| `getIframe` | `POST /api/v2/customer/promotions/iframe/` |
| `verify` | `GET /api/v2/customer/promotions/validate/{token}` |
| `activate` | `PATCH /api/v2/customer/promotions/validate/{token}` |

### VouchersRepository endpoints

| Method | Request |
|---|---|
| `redeemVoucher` | `POST /api/v2/customer/promotions/voucher/` |
| `previewGiftCard` | `POST /api/v2/customer/promotions/gift-card/preview/` |
| `redeemGiftCard` | `POST /api/v2/customer/promotions/gift-card/redeem/` |

<!-- endpoints:end -->

## 10. Model reference

Every type the SDK returns or accepts, with its Kotlin properties and the JSON keys they map to. A `?` means the field can be absent or null.

### Customer

| Field | Type | Description |
|-------|------|-------------|
| id | String | Unique ID |
| email | String? | Email address |
| firstName | String? | First name |
| lastName | String? | Last name |
| fullName | String? | Full name |
| phoneNumber | String? | Phone number |
| phoneVerified | Boolean? | Whether the phone number has been verified (`phone_verified`). Changing the number resets it on the server |
| wallet | Double? | Wallet balance |
| walletCurrency | String? | Wallet currency |
| referralCode | String? | User's referral code (decodes `referral_code` or `unique_referral_code`) |
| acquisitionSource | String? | How the customer was acquired |
| signedInWithProvider | Boolean? | Social sign-in flag |
| preferredLanguage | String? | Language preference |
| preferredCurrency | String? | Currency preference |
| loyaltyProvider | String? | `kreds` or `mokafaa` |
| mokafaaEnrollment | MokafaaEnrollment? | Mokafaa enrolment state |
| mokafaaEnabled | Boolean? | Whether Mokafaa is available to this customer (`mokafaa_enabled`) |
| mokafaaCicNo | String? | The customer's Mokafaa identifier (`mokafaa_cic_no`) |
| externalReference | String? | Your own reference for this customer, if the tenant sets one (`external_reference`) |
| receiveMarketingEmail | Boolean? | `null` = the API did not say |
| receiveMarketingPush | Boolean? | `null` = the API did not say |
| receiveAccountEmail | Boolean? | `null` = the API did not say |
| receiveAccountSms | Boolean? | `null` = the API did not say |
| receiveAccountPush | Boolean? | `null` = the API did not say |
| receivePurchaseEmail | Boolean? | `null` = the API did not say |
| receivePurchasePush | Boolean? | `null` = the API did not say |
| receiveViberMessages | Boolean? | `null` = the API did not say |

### Country

| Field | Type | Description |
|-------|------|-------------|
| name | String | Country name |
| code | String | Country code (e.g. "US") |
| flag | String | Flag emoji |
| slug | String | URL slug |
| destinations | List\<SupportedCountry\> | Supported countries in region |
| isRegion | Boolean | True if this is a region (not a single country) |
| fromPrice | String? | Starting price, server text verbatim |
| currency | String? | Currency code |
| currencyObject | CurrencyObject? | Currency details |
| flagCss | String | CSS class for a sprite-sheet flag, for web reuse (`flag_css`) |
| **Computed properties** | — | Derived in Kotlin from the fields above; not part of the JSON |
| fromPriceValue | Double? | `fromPrice` parsed, for arithmetic |
| isGlobal | Boolean | True when `code` is the global destination code `2A` |

### Destination

| Field | Type | Description |
|-------|------|-------------|
| code | String? | Country code |
| name | String? | Country name |
| slug | String? | URL slug |
| region | String? | Region name |

### PackagePlan

| Field | Type | Description |
|-------|------|-------------|
| name | String | Package name |
| price | String? | Full price, server text verbatim. `null` when the API leaves it out |
| convertedPrice | Double? | Price in the user's currency (still a `Double?`) |
| data | Double? | Data in GB (-1 = unlimited). `null` when the API leaves it out |
| country | Country | Associated country |
| currency | String | Currency code |
| currencyObject | CurrencyObject | Currency details |
| planType | String | Plan type |
| network | List\<String\>? | Carrier networks the plan roams on |
| packageSlug | String | URL slug |
| validityDays | Long? | Validity in days. `null` when the API leaves it out |
| packageTypeId | Long | Unique package ID |
| supportedCountries | List\<SupportedCountry\> | Countries covered |
| discountedPrice | String? | Discounted price, server text verbatim |
| earnPercentage | Double? | Kreds earn percentage |
| dataCap | String? | Fair usage data cap |
| throttleSpeed | String? | Throttled speed after cap |
| kycDisplay | String | KYC requirement text to show before purchase (`kyc_display`) |
| bestConnectivity | String | Network the API recommends for this destination (`best_connectivity`) |
| activationPolicy | String | When validity starts, e.g. on first connection (`activation_policy`) |
| nameAdditionalText | String | Qualifier shown after the package name (`name_additional_text`) |
| validityDaysDisplay | String | Validity already formatted for display (`validity_days_display`) |
| discountLabel | String | Badge text for the discount, when there is one (`discount_label`) |
| discountPercentage | String? | Discount percentage as server text (`discount_percentage`) |
| promoCode | CheckoutCouponResponse? | The promo code already applied to this price, if any (`promo_code`) |
| **Computed properties** | — | Derived in Kotlin from the fields above; not part of the JSON |
| isUnlimited | Boolean | True if data is -1. False when `data` is `null` |
| purchasePrice | String? | `discountedPrice ?: price`. `null` when both are `null` |
| priceValue | Double? | `price` parsed. `null` when `price` is `null` |
| discountedPriceValue | Double? | `discountedPrice` parsed |
| purchasePriceValue | Double? | `purchasePrice` parsed. `null` when `purchasePrice` is `null` |
| isFreePurchase | Boolean | True if `purchasePriceValue` is 0. False when `purchasePrice` is `null` |
| hasDiscount | Boolean | True if discounted |

### AssignedEsim

| Field | Type | Description |
|-------|------|-------------|
| iccid | String | eSIM ICCID |
| name | String? | Custom name |
| country | Country? | Associated country |
| orderUUID | String? | Order reference |
| profile | EsimProfile? | eSIM profile details (nullable since 2.0) |
| assignedDate | String | Date assigned |
| packages | List\<PackageDetail\> | Active packages |
| dataUsageRemainingBytes | Double | Remaining data (bytes) |
| dataUsageRemainingGigabytes | Double | Remaining data (GB) |
| isArchived | Boolean | Archived flag |
| isAutoTopUp | Boolean | Auto top-up enabled |
| isPrimary | Boolean | Primary eSIM flag |
| isUniversal | Boolean | Universal eSIM flag |
| androidSha | Boolean | Android SHA support |
| orderNumber | String? | Order number |
| dateActivatedEpoch | Long? | Activation timestamp |
| dateExpiryEpoch | Long? | Expiry timestamp |
| daysLeftToExpiry | Int? | Days until expiry |
| smDpAddress | String? | SM-DP+ address, for direct install |
| activationCode | String? | Activation code, for direct install |
| qrCodeImageBase64 | String? | QR image, when `includeBase64QrCode = true` |
| esimProvider | String? | Provider name |
| **Computed properties** | — | Derived in Kotlin from the fields above; not part of the JSON |
| canInstallDirectly | Boolean | True when `smDpAddress` and `activationCode` are both present |
| hasUnlimitedPackage | Boolean | True when remaining GB is -1 |

### OrderDetail

| Field | Type | Description |
|-------|------|-------------|
| iccid | String? | eSIM ICCID |
| country | Country? | Country |
| qrCode | String? | QR code string |
| qrCodeImageBase64 | String? | QR code as base64 image |
| activationCode | String? | eSIM activation code |
| finalPrice | String? | Final charged price, server text verbatim |
| orderDate | String | Purchase date |
| orderNumber | Int | Order number |
| orderStatus | String | Current status |
| orderType | String | "buy" or "top-up" |
| packageTypeId | Int? | Package type |
| packageName | String | Package name |
| packageDataSize | Double? | Data size |
| packageValidity | Int? | Validity days |
| currency | String | Currency code |
| currencyObject | CurrencyObject | Currency details |
| price | String? | Original price (`purchase_price`), server text verbatim |
| discountAmount | String? | Discount applied, server text verbatim |
| discountCode | String | Promo code used |
| paymentMethod | PaymentMethod | How it was paid |
| paymentStatus | String? | Payment status (`payment_status`); absent on orders that do not report one |
| loyaltyPointsEarned | LoyaltyPointsDetail? | Kreds earned |
| loyaltyPointsSpent | LoyaltyPointsDetail? | Kreds spent |
| customerId | String? | Customer the order belongs to (`customer_id`) |
| countryCode | String? | Destination country code (`country_code`) |
| countryName | String? | Destination country name (`country_name`) |
| smDpAddress | String? | SM-DP+ server address — half of what the eSIM install needs (`sm_dp_address`) |
| esimProfile | EsimProfile? | The provisioned profile, once the order completes (`profile`) |
| packageInfo | PackagePlan? | The package that was bought (`package`) |
| transactionId | String? | Payment gateway transaction reference (`transaction_id`) |
| tracked | Boolean | Whether the conversion has already been reported by `trackOrder` (`conversion_tracked`) |
| detail | String? | Message returned instead of an order when the lookup failed |
| passwordResetEncoded | String? | Token for the set-a-password flow after a guest purchase (`password_reset_encoded`) |
| **Computed properties** | — | Derived in Kotlin from the fields above; not part of the JSON |
| priceValue | Double? | `price` parsed. `null` when `price` is `null` |
| finalPriceValue | Double? | `finalPrice` parsed. `null` when `finalPrice` is `null` |
| discountAmountValue | Double? | `discountAmount` parsed. `null` when `discountAmount` is `null` |

### OrderSettlement

Returned by `OrdersRepository.awaitSettlement`. A sealed class with three results:

| Result | Fields | Meaning |
|--------|--------|---------|
| `OrderSettlement.Fulfilled` | `order: OrderDetail` | Non-empty `iccid` and `payment_status` `success` (`order_status` `success` when `payment_status` is absent or blank) |
| `OrderSettlement.Failed` | `order: OrderDetail?` | `payment_status` or `order_status` is `failed`, `cancelled`, `canceled`, `declined` or `expired`, trimmed and lowercased. `order` is `null` when the full order could not be read (decode failure, request failure or timeout) |
| `OrderSettlement.Pending` | — | The outcome is unknown: the timeout elapsed or every check failed. It does not mean the customer did not pay. Cancelling the calling coroutine cancels the wait as usual (`CancellationException`); no settlement is returned |

`OrderDetail.isFulfilled` and `OrderDetail.isSettlementFailure` apply the same rules to an order you already hold. They are top-level extension properties in `io.esimplified.sdk.model`, so they need two imports:

```kotlin
import io.esimplified.sdk.model.isFulfilled
import io.esimplified.sdk.model.isSettlementFailure
```

### PaymentResponse

| Field | Type | Description |
|-------|------|-------------|
| detail | String? | Error detail |
| transaction | Transaction? | Transaction info |
| type | String? | Error classification when the request was rejected |
| message | String? | Human-readable error message when the request was rejected |

### Transaction

| Field | Type | Description |
|-------|------|-------------|
| uri | String? | Stripe intent secret or payment URL |
| orderId | String? | Order UUID |
| zeroCharge | Boolean | True if fully paid with Kreds |
| customerRef | String? | Customer reference |
| ephemeralKey | String? | Stripe ephemeral key |
| publishableKey | String? | Stripe publishable key |
| isIntent | Boolean | True if Stripe PaymentIntent |

### CheckoutCouponResponse

| Field | Type | Description |
|-------|------|-------------|
| valid | Boolean | Whether code is valid |
| detail | String? | Message |
| discount | String? | Discount description |
| percentage | Double? | Discount percentage |
| productType | String? | Product type restriction |
| **Computed properties** | — | Derived in Kotlin from the fields above; not part of the JSON |
| isRemovable | Boolean | Whether the customer may clear this code — valid, a non-zero percentage, and not a Visa reward |

### CheckStockResponse

| Field | Type | Description |
|-------|------|-------------|
| stock | Boolean | In stock |
| packageInfo | PackagePlan? | Package details (nullable since 2.0) |
| promoCode | CheckoutCouponResponse? | The applied promo the stock check reports, `null` when there is none (nullable since 3.4.0) |

### KredsLoyaltyBalanceResponse

| Field | Type | Description |
|-------|------|-------------|
| totalLoyaltyPoints | Int | Total points |
| totalLoyaltyPointsDetail | LoyaltyPointsDetail | Detailed balance |

### LoyaltyPointsDetail

| Field | Type | Description |
|-------|------|-------------|
| amount | String? | Amount in currency, server decimal text verbatim — display it, do not do arithmetic on it |
| amountLocalCurrency | String? | Same amount converted to the customer's preferred currency, also verbatim text |
| amountLocalCurrencyCents | Int? | The preferred-currency amount in minor units, safe for arithmetic |
| currency | CurrencyObject | Currency info. Already the preferred currency — the server fills it from the accept-currency request header |
| original | LoyaltyPointsOriginal? | The pre-conversion USD amount, when the server converted |
| resolvedAmount | String | Computed. First non-empty of `amount`, `amountLocalCurrency`, `original.amountUSD`, else `"0.00"` |
| resolvedCurrencyIso | String | Computed. `currency.isoCode` |

### CurrencyObject

| Field | Type | Description |
|-------|------|-------------|
| symbol | String | e.g. "$" |
| isoCode | String | e.g. "USD" |

### PaymentMethod (Enum)

| Value | `displayName` | `shouldShowAmount` |
|-------|---------------|--------------------|
| STRIPE_INTENT | Stripe | true |
| STRIPE_CHECKOUT | Stripe | true |
| SMARTPAY | SmartPay | true |
| AGENT_PAYMENT | Agent Payment | true |
| COMPLIMENTARY | Complimentary | false |
| VOUCHER | Voucher | false |
| SPLIT_PAYMENT | Split Payment | true |
| PAY_WITH_POINTS | Pay with Points | true |
| UNKNOWN | Payment | false |

Decoding is total: any wire value the enum does not recognise becomes `UNKNOWN` rather than throwing, so a new backend payment method will not break an older app. The public `PaymentMethodSerializer` object implements this; it is wired up by the `@Serializable(with = …)` annotation and you never call it yourself.

### NotificationSettings

| Field | Type | Description |
|-------|------|-------------|
| type | String | Notification type |
| enabled | Boolean | Enabled flag |

### UserLocationResponse

Returned by `UserRepository.getUserLocation`.

| Field | Type | Description |
|-------|------|-------------|
| location | LocationDetails? | Location info |

### LocationDetails

| Field | Type | Description |
|-------|------|-------------|
| country | String? | Country name |
| countryCode | String? | Country code |
| city | String? | City |
| lat | Double? | Latitude |
| lon | Double? | Longitude |
| timezone | String? | Timezone |

### EsimProfile

| Field | Type | Description |
|-------|------|-------------|
| eid | String? | eUICC identifier of the device the profile is on |
| imsi | Long? | IMSI assigned to the profile |
| iccid | String? | ICCID |
| state | EsimProfileState? | ENABLED, DOWNLOADED, INSTALLED, DISABLED, DELETED, RELEASED, ERROR |
| status | String? | State as server text, more detailed than `state` (`state_message`) |
| activationCode | String? | Activation code |
| ccRequired | Boolean? | Whether a confirmation code is needed to install (`cc_required`) |
| releaseDate | Long? | Release date as an epoch value (`release_date`) |
| releaseDateUtc | String? | The same release date as a UTC string (`release_date_utc`) |
| lastOperationDate | Long? | Last profile operation as an epoch value (`last_operation_date`) |
| lastOperationDateUtc | String? | The same date as a UTC string (`last_operation_date_utc`) |
| reuseEnabled | Boolean? | Whether the profile may be installed again (`reuse_enabled`) |
| reuseRemainingCount | Int? | Installs still allowed (`reuse_remaining_count`) |
| policy | ProfileReusePolicy? | Reuse type and maximum count (`profile_reuse_policy`) |
| **Computed properties** | — | Derived in Kotlin from the fields above; not part of the JSON |
| installed | Boolean | True when `state` is ENABLED, DOWNLOADED, INSTALLED or DISABLED |
| isDeleted | Boolean | True when `state` is DELETED |

### VisaRewardsResponse

| Field | Type | Description |
|-------|------|-------------|
| eligible | Boolean | User eligible |
| status | Int? | Status code |
| detail | String? | Detail message |
| redeemed | Boolean | Already redeemed |
| reward | String? | Reward description |
| used | Int? | Claims used (nullable since 2.0) |
| allowed | Int? | Total allowed (nullable since 2.0) |
| remaining | Int? | Remaining claims (nullable since 2.0) |
| details | String? | Longer detail message; separate from `detail` on the wire (`details`) |
| redirectURl | String? | Where to send the customer to claim the reward (`redirect_url`) |
| validityDays | Int? | Reward validity |
| dataGB | Double? | Data reward amount |
| **Computed properties** | — | Derived in Kotlin from the fields above; not part of the JSON |
| remainingOrAllowed | Int? | `remaining ?: allowed` |
| orderUuid | String? | The order created by a redeem: the `id` query item of `redirect_url`, else the text after its last `=` |

### VoucherRedeemResponse

| Field | Type | Description |
|-------|------|-------------|
| redeemed | Boolean | Success flag |
| redirectUrl | String? | Redirect URL after redeem |
| orderUUID | String? | Extracted order ID (computed) |

### GiftCardPackage

The package a gift-card PIN unlocks. Returned inside `GiftCardPreviewResponse` and, on a 200, `GiftCardRedeemResponse`.

| Field | Type | Description |
|-------|------|-------------|
| packageTypeId | Int? | Package type id (`package_type_id`) |
| name | String | Package name, e.g. "France 3 GB 30 Days"; empty when the API omits it |
| country | String? | ISO country code the plan covers, e.g. "FR" |
| data | String? | Data allowance as text, e.g. "3 GB" |
| validityDays | Int? | Validity in days (`validity_days`) |

### GiftCardPreviewResponse

Returned by `VouchersRepository.previewGiftCard`.

| Field | Type | Description |
|-------|------|-------------|
| giftCardPackage | GiftCardPackage? | The package the PIN unlocks (`package` on the wire). `null` when the API leaves it out |

### GiftCardRedeemResponse

Returned by `VouchersRepository.redeemGiftCard`. A 200 fills the first group, a 201 the second; the computed flags tell them apart.

| Field | Type | Description |
|-------|------|-------------|
| redeemed | Boolean? | `true` on a 200 |
| orderUUID | String? | The order created by the redemption (`order_uuid`), on both statuses |
| giftCardPackage | GiftCardPackage? | The package redeemed (`package`), on a 200 |
| redirectUrl | String? | Storefront path such as `order/1001?id=<uuid>` (`redirect_url`), on a 200; navigate by `orderUUID` instead |
| success | Boolean? | `true` on a 201 |
| message | String? | The backend's explanation, on a 201 |
| email | String? | The address the verification code went to, on a 201 |
| **Computed properties** | — | Derived in Kotlin from the fields above; not part of the JSON |
| isRedeemed | Boolean | `redeemed == true` |
| awaitsEmailVerification | Boolean | Not redeemed and `success == true`: the order exists, the eSIM follows email verification |

### RatingApiResponse

| Field | Type | Description |
|-------|------|-------------|
| storeName | String | Store name |
| verdict | String | Summary verdict |
| reviewCount | Int | Review count |
| resultsCount | Int | Results count |
| rating | Double? | Average rating |
| reviews | List\<Review\>? | Individual reviews |
| stats | Stats? | Company totals and per-star counts |

### Review

| Field | Type | Description |
|-------|------|-------------|
| type | String? | Review type |
| typeLabel | String? | Human-readable type |
| rating | Int? | Star rating |
| title | String? | Review title |
| comments | String? | Review body |
| author | Author? | Author name and location |
| dateCreated | String? | Creation date |
| timeAgo | String? | Relative date |
| sku | String? | Package SKU the review is about |

### Faq

| Field | Type | Description |
|-------|------|-------------|
| question | String | FAQ question |
| answer | String | FAQ answer |

### ThemePage

| Field | Type | Description |
|-------|------|-------------|
| urlPath | String? | Path the theme applies to |
| featuredImage | ThemeImage? | Featured image (url + accent) |
| color | String? | Accent colour |

### ThemeDestination

| Field | Type | Description |
|-------|------|-------------|
| image | ThemeImage? | Destination image |
| gallery | List\<String\>? | Gallery image URLs |
| countryCode | String? | Country code the theme belongs to |

### Localization

| Field | Type | Description |
|-------|------|-------------|
| defaultCurrency | String? | The tenant's default currency code, empty when the tenant has none set; `null` when currencies were not requested |
| currencies | List\<SupportedCurrency\> | Supported currencies; empty when not requested |
| defaultLanguage | String? | The tenant's default language code; `null` when languages were not requested |
| languages | List\<SupportedLanguage\> | Supported languages; empty when not requested |

### LocalizationInclude (Enum)

| Value | Sent as | Meaning |
|-------|---------|---------|
| CURRENCIES | `currencies` | Fetch the currency list only |
| LANGUAGES | `languages` | Fetch the language list only |

### SupportedCurrency

| Field | Type | Description |
|-------|------|-------------|
| code | String | ISO 4217 code, e.g. `USD` |
| name | String? | Display name |
| symbol | String? | Currency symbol |

### SupportedLanguage

| Field | Type | Description |
|-------|------|-------------|
| code | String | Language code, e.g. `en` |
| name | String? | Display name |

### OrdersPage

| Field | Type | Description |
|-------|------|-------------|
| orders | List\<OrderHistoryItem\> | Orders in this page |
| totalCount | Int | Total orders |
| hasMore | Boolean | More pages available |

### PackagesPage

| Field | Type | Description |
|-------|------|-------------|
| packages | List\<PackagePlan\> | Packages in this page |
| totalCount | Int | Total packages |
| promoCode | CheckoutCouponResponse? | Promo code attached to the page |

---

## 10b. Customer and profile models

### CustomerDetails

The mutable customer payload. You build this yourself to pass into `PaymentsRepository.getPaymentIntent`.

| Field | Type | Description |
|-------|------|-------------|
| id | String? | Customer ID (`customer_id`) |
| email | String? | Email address |
| password | String? | Password, when the call creates an account |
| firstName | String? | Given name |
| lastName | String? | Family name |
| fullName | String? | Full name, when the backend supplies it pre-joined |
| phoneNumber | String? | Phone number in E.164 |
| referredBy | String? | Referral code the customer signed up under |
| newId | String? | Replacement customer ID, on a profile merge |
| newEmail | String? | Replacement email, when changing the address |
| marketingConsent | Boolean? | Marketing opt-in (`marketing_opt_in`) |
| loyaltyElection | String? | Loyalty programme elected at signup |

### ProfileResponse

Returned by `AuthRepository.register` and `UserRepository.updateProfile`.

| Field | Type | Description |
|-------|------|-------------|
| id | String? | Customer ID |
| email | String? | Email address |
| detail | String? | Backend detail message |
| message | String? | Backend message |
| success | Boolean? | Whether the operation succeeded |
| updated | Boolean? | Whether an existing record was changed |
| referral | String? | Referral identifier |
| referralCode | String? | The customer's own referral code |
| mokafaa | MokafaaElection? | Whether the customer elected Mokafaa at registration |

### CustomerForgetPassword

Forgot-password request payload. Built internally by `AuthRepository.forgotPassword`.

| Field | Type | Description |
|-------|------|-------------|
| id | String? | Customer ID |
| email | String? | Email address to send the reset link to |

### CustomerForgetPasswordResponse

| Field | Type | Description |
|-------|------|-------------|
| id | String? | Customer ID |
| email | String? | Email the reset was sent to |
| detail | String? | Backend detail message |

### CustomerChangePassword

Change/reset password request payload. Built internally by `AuthRepository.changePassword` and `resetPassword`.

| Field | Type | Description |
|-------|------|-------------|
| id | String? | Customer ID |
| email | String? | Email address |
| token | String? | Password reset token (`password_reset_token`), for the reset flow |
| password | String? | Current password, for the change flow |
| newPassword | String | The new password. The only non-optional field |

### ChangePasswordResponse

| Field | Type | Description |
|-------|------|-------------|
| customer | Customer? | Updated profile (`customer_details`) |
| success | Boolean | Whether the password was changed (`password_reset`) |
| detail | String? | Backend detail message |

### UpdateCustomerPreferencesRequest

Built internally by `UserRepository.updatePreferences`.

| Field | Type | Description |
|-------|------|-------------|
| preferredLanguage | String? | Preferred language code |
| preferredCurrency | String? | Preferred currency ISO code |

### VerifyEmailRequest

Built internally by `AuthRepository.verifyEmail`.

| Field | Type | Description |
|-------|------|-------------|
| email | String | Email address being verified |
| token | String? | Verification token from the email link (`email_verification_token`) |
| orderUUID | String? | Order this verification belongs to, if any |
| code | String? | The 6-digit code from the email |

Only non-null fields are sent.

### VerifyEmailResponse

| Field | Type | Description |
|-------|------|-------------|
| email | String? | The verified email address |
| detail | String? | Backend detail message |
| isVerified | Boolean | Whether the address is now verified (`email_verified`) |
| newlyVerified | Boolean? | The backend's `newly_verified` flag. `null` when the backend does not send it |

### PhoneOtpChannel (Enum)

| Value | Wire value |
|-------|------------|
| `SMS` | `sms` |
| `WHATSAPP` | `whatsapp` |

### PhoneOtpSendRequest

Built internally by `PhoneVerificationRepository.sendCode`.

| Field | Type | Description |
|-------|------|-------------|
| phoneNumber | String | Number in international format (`phone_number`) |
| channel | PhoneOtpChannel | Delivery channel |

### PhoneOtpSendResponse

| Field | Type | Description |
|-------|------|-------------|
| phoneNumber | String | The normalised number the code went to (`phone_number`) |
| channel | PhoneOtpChannel? | The channel used |

### PhoneOtpVerifyRequest

Built internally by `PhoneVerificationRepository.verifyCode`.

| Field | Type | Description |
|-------|------|-------------|
| code | String | The 6-digit code |

### PhoneOtpVerifyResponse

| Field | Type | Description |
|-------|------|-------------|
| phoneNumber | String | The verified number (`phone_number`) |
| phoneVerified | Boolean | `true` once verified (`phone_verified`) |

### DeleteProfileResponse

| Field | Type | Description |
|-------|------|-------------|
| deleted | Boolean | Whether the account was deleted |

### CountryCode

A phone-number country code. Standalone helper — no repository returns it. Parse a list you ship yourself with `CountryCode.getAllFrom(json)`, which returns an empty list rather than throwing if the JSON will not decode.

| Field | Type | Description |
|-------|------|-------------|
| id | String | Identifier |
| name | String | Country name |
| emoji | String | Flag emoji (`flag`) |
| isoCode | String | ISO country code (`code`) |
| dialCode | String | International dialling prefix |
| pattern | String | Local number format pattern |
| limit | Int | Maximum national number length |

---

## 10c. Token models

These describe the OAuth2 exchange the SDK performs for you. Token handling is internal; you receive a `GetTokenResponse` from `AuthRepository.login` and `AuthRepository.signInWithGoogle`. On a response either method returns, `user` and `accessToken` are always set.

### GetTokenResponse

| Field | Type | Description |
|-------|------|-------------|
| accessToken | String? | OAuth2 access token |
| expiresIn | Int | Lifetime in seconds. Defaults to `3600` |
| tokenType | String? | Token type, e.g. `Bearer` |
| scope | String? | Granted scopes |
| refreshToken | String? | Refresh token |
| user | Customer? | The authenticated profile |
| error | String? | Error code, when the exchange failed |
| detail | String? | Backend detail message |
| description | String? | Human-readable error (`error_description`) |
| newUser | Boolean? | `true` when a provider sign-in created the account (`new_user`); absent otherwise |

### GetTokenIntrospectResponse

Token introspection result. Public, but not returned by any repository method.

| Field | Type | Description |
|-------|------|-------------|
| exp | Int? | Expiry as a Unix timestamp |
| scope | String? | Granted scopes |
| isActive | Boolean | Whether the token is still active (`active`) |
| username | String? | Subject of the token |
| clientId | String? | OAuth2 client the token was issued to |

---

## 10d. Catalogue and eSIM models

### SupportedCountry

A minimal country reference inside a region or package.

| Field | Type | Description |
|-------|------|-------------|
| name | String | Country name (`country_name`) |
| code | String | ISO country code (`country_code`) |

### PackageDetail

Per-package usage and validity on an `AssignedEsim`. Byte and gigabyte counters are `Double`.

| Field | Type | Description |
|-------|------|-------------|
| status | String | Package status |
| packageID | String? | Package identifier |
| packageTypeID | Long? | Package type identifier |
| dateExpiryEpoch | Long? | Expiry, Unix epoch seconds |
| dateActivatedEpoch | Long? | Activation, Unix epoch seconds |
| dateTerminatedEpoch | Long? | Termination, Unix epoch seconds |
| supportedCountries | List\<SupportedCountry\> | Countries this package covers |
| dateCreatedUTC | String? | Creation timestamp, UTC text |
| dateCreatedEpoch | Long? | Creation, Unix epoch seconds |
| packageCountryName | String | Country the package was sold for |
| packageCountryCode | String? | ISO code of that country |
| voiceUsageRemainingSeconds | Long | Voice seconds remaining |
| dataUsageRemainingGigabytes | Double | Data remaining in GB. `-1.0` means unlimited |
| dataUsageRemainingBytes | Double | Data remaining in bytes |
| dataAllowanceGigabytes | Double | Total allowance in GB. `-1.0` means unlimited |
| dataAllowanceBytes | Double | Total allowance in bytes |
| dataUsedBytes | Double? | Data consumed in bytes (`data_usage_bytes`) |
| smsUsageRemainingNums | Int | SMS remaining |
| windowActivationStartEpoch | Long | Activation window opens, epoch seconds |
| windowActivationEndEpoch | Long | Activation window closes, epoch seconds |
| windowActivationStartUtc | String? | Activation window opens, UTC text |
| windowActivationEndUtc | String? | Activation window closes, UTC text |
| timeAllowanceSeconds | Double | Validity in seconds |
| timeAllowanceDays | Double | Validity in days |
| statusMessage | String | Human-readable status |
| hasUnlimitedPackage | Boolean | Computed. True when allowance or remaining GB is `-1.0` |

### EsimInfo

Compact eSIM metadata carried on an order.

| Field | Type | Description |
|-------|------|-------------|
| assignedDate | String | When the eSIM was assigned |
| iccid | String | ICCID |
| matchingId | String | SM-DP+ matching ID, the activation code's second half |
| premium | Boolean | Whether this is a premium profile |
| smDpAddress | String | SM-DP+ server address |
| androidSha | Boolean | Whether the profile supports Android direct install |
| country | String | Country the eSIM was issued for |
| esimName | String? | Customer-assigned nickname |
| isUniversal | Boolean | Whether the profile is a universal (multi-region) one |

### EsimProfileState (Enum)

State of an eSIM profile on the SM-DP+ platform, as used by `EsimProfile.state`.

| Value | Meaning |
|-------|---------|
| ENABLED | Installed and active on the device |
| DOWNLOADED | Downloaded to the device, not yet enabled |
| INSTALLED | Installed on the device |
| DISABLED | Installed but switched off |
| DELETED | Removed from the device |
| RELEASED | Released by the platform, not yet downloaded |
| ERROR | The profile is in an error state |

`EsimProfile.installed` is true for ENABLED, DOWNLOADED, INSTALLED and DISABLED. `EsimProfile.isDeleted` is true only for DELETED.

### ProfileReusePolicy

How many times an eSIM profile may be re-downloaded. Reached via `EsimProfile.policy`.

| Field | Type | Description |
|-------|------|-------------|
| type | String? | Reuse policy type (`reuse_type`) |
| count | Int? | Maximum number of reuses (`max_count`) |

### QrCode

| Field | Type | Description |
|-------|------|-------------|
| imageBase64 | String? | QR code PNG as base64 |
| imageUrl | String? | Hosted URL for the same QR code |

### RestrictedCountry

A country with purchase restrictions. Public, but not returned by any repository method in 2.0.0.

| Field | Type | Description |
|-------|------|-------------|
| countryCode | String | ISO code of the restricted country |
| restrictionType | RestrictionType | Whether the restriction is global or local |
| restrictedFor | List\<RestrictedFor\>? | Countries the restriction applies to |

### RestrictedFor

| Field | Type | Description |
|-------|------|-------------|
| countryCode | String | ISO code of the affected country |
| countryName | String | Name of the affected country |

### RestrictionType (Enum)

| Value | Wire value | Meaning |
|-------|-----------|---------|
| GLOBAL | `global` | Restricted everywhere |
| LOCAL | `local` | Restricted only for the countries in `restrictedFor` |

---

## 10e. Order and payment models

### OrderHistoryItem

A summary order for history lists. Its money fields are server-verbatim `String?`s and, unlike `OrderDetail`, have **no** `…Value: Double` companions — parse them yourself if you need arithmetic.

| Field | Type | Description |
|-------|------|-------------|
| esim | EsimInfo | eSIM issued for this order |
| orderNumber | Int? | Human-facing order number |
| orderUUID | String | Order UUID, the key for `getOrderDetails` |
| orderType | String | `buy` or `top-up` |
| packageId | String | Package identifier |
| packageName | String | Package display name |
| packageTypeId | Int? | Package type identifier |
| finalPrice | String? | Amount charged, verbatim decimal text |
| purchasePrice | String? | List price before discount, verbatim decimal text |
| discountAmount | String? | Discount applied, verbatim decimal text |
| discountCode | String | Promo code used |
| purchaseDate | String | Purchase timestamp |
| purchaseCurrency | String | Currency ISO code |
| purchaseCurrencyObject | CurrencyObject | Symbol and ISO code for rendering |
| paymentStatus | String | Payment status |
| paymentMethod | PaymentMethod | How it was paid. Unrecognised values decode to `UNKNOWN` |
| country | Country? | Destination country |
| loyaltyPointsEarned | LoyaltyPointsDetail? | Points earned (`points_earned`) |
| loyaltyPointsSpent | LoyaltyPointsDetail? | Points spent (`points_spent`) |
| user | String | User reference |
| conversionTracked | Boolean | Whether `trackOrder` has already run for this order |
| purchaseCountry | PurchaseCountry? | Country the purchase was made from |

### PurchaseCountry

| Field | Type | Description |
|-------|------|-------------|
| iso | String | Two-letter ISO code |
| name | String | Country name |
| iso3 | String | Three-letter ISO code |
| flag | String | Flag emoji |
| isRegion | Boolean | Whether this is a region rather than a single country |

### OrderInfo

A standalone order view. Public, but not returned by any repository method in 2.0.0 — use `OrderDetail` from `OrdersRepository.getOrderDetails`. Money fields are verbatim `String?`s with no `…Value` companions.

| Field | Type | Description |
|-------|------|-------------|
| detail | String? | Backend detail message |
| customer | Customer? | Purchasing customer |
| esim | EsimInfo? | eSIM issued |
| qrCode | QrCode? | QR code for installation |
| iccid | String? | ICCID |
| orderType | String? | `buy` or `top-up` |
| orderUuid | String | Order UUID. The one required value |
| packageId | String? | Package identifier |
| packageName | String? | Package display name |
| packageTypeId | Int? | Package type identifier |
| discountAmount | String? | Discount applied, verbatim decimal text |
| discountCode | String? | Promo code used |
| finalPrice | String? | Amount charged, verbatim decimal text |
| purchasePrice | String? | List price, verbatim decimal text |
| purchaseCountry | Country? | Country the purchase was made from |
| purchaseCurrency | String? | Currency ISO code |
| purchaseDate | String? | Purchase timestamp |

### PaymentRequest

The payload you build for `PaymentsRepository.getPaymentIntent`. Use the nested constants rather than raw strings: `PaymentRequest.Type.BUY` / `TOP_UP`, and `PaymentRequest.Method.STRIPE_INTENT` / `STRIPE_CHECKOUT` / `SMARTPAY`.

| Field | Type | Description |
|-------|------|-------------|
| type | String | `buy` or `top-up`. Required |
| iccid | String? | Target eSIM for a top-up. Null for a new purchase |
| customer | CustomerDetails | Purchasing customer. Required |
| packageTypeId | Int | Package being bought. Required. Note `PackagePlan.packageTypeId` is a `Long` — narrow it |
| paymentMethod | String | `stripe_intent`, `stripe_checkout` or `smartpay`. Required |
| autoTopUp | Boolean? | Enable automatic top-up on the resulting eSIM. Serialised only when set |
| savePaymentMethod | Boolean? | Store the card for reuse. Serialised only when set |
| loyaltyPointsAmount | Double? | Kreds value to apply |
| loyaltyProvider | String? | `kreds` or `mokafaa`. See `LoyaltyProvider` |
| loyaltyPointsToUse | Int? | Mokafaa points to burn |
| couponId | String? | Promo code to apply |
| storedPaymentMethod | String? | A saved card's `paymentMethodId` to charge directly. Serialised only when set |
| redirectUrl | String? | Where SmartPay returns the customer (`redirect_url`); serialised only when set |
| discountCode | String? | A partner discount code (`discount_code`) the stored-card charge is priced under. Serialised only when set |

### TransactionType (Enum)

What `PaymentsRepository.payWithStoredPaymentMethod` and `startSmartPayPayment` take as `transactionType`. The SDK sends `value` as the payment's `type`.

| Value | `value` | Meaning |
|-------|---------|---------|
| `BUY` | `buy` | A new eSIM |
| `TOP_UP` | `top-up` | A top-up for the eSIM named by `iccid` |

### SavedPaymentMethod

A card the backend has on file for the customer. Returned by `PaymentsRepository.getPaymentMethods` and `verifyPaymentMethod`.

| Field | Type | Description |
|-------|------|-------------|
| paymentMethodId | String | Stripe payment method id (`payment_method_id`). Pass it to `payWithStoredPaymentMethod`, `verifyPaymentMethod` and `deletePaymentMethod` |
| cardBrand | String | Card brand as the backend sends it (`card_brand`), e.g. `"visa"` |
| cardLast4 | String | Last four digits of the card number (`card_last4`) |
| cardExpMonth | Int? | Expiry month (`card_exp_month`), 1–12. Null when the backend does not send it |
| cardExpYear | Int? | Four-digit expiry year (`card_exp_year`). Null when the backend does not send it |

### PaymentMethodSetupIntent

A Stripe SetupIntent for collecting a new card without charging it. Returned by `PaymentsRepository.createPaymentMethodSetupIntent`.

| Field | Type | Description |
|-------|------|-------------|
| clientSecret | String | SetupIntent client secret (`client_secret`) for Stripe's card sheet. Required: a response without it fails to decode |
| customerId | String? | Stripe customer id (`customer_id`) |
| publishableKey | String? | Stripe publishable key (`publishable_key`). Null on a backend that does not send it |

### DeletePaymentMethodResponse

The backend's confirmation that a saved card was removed. Returned by `PaymentsRepository.deletePaymentMethod`.

| Field | Type | Description |
|-------|------|-------------|
| detail | String? | Confirmation message (`detail`), e.g. `"Payment method removed."` |

### VerifyPaymentMethodRequest

Card eligibility payload. Built internally by `PaymentsRepository.verifyPaymentMethod` — you pass the two strings.

| Field | Type | Description |
|-------|------|-------------|
| paymentMethodId | String | The saved card's `paymentMethodId` (`payment_method_id`). Required |
| discountCode | String | The partner discount code to check the card against (`discount_code`). Required |

### CheckoutCouponRequest

Promo code payload. Built internally by `PromoCodeRepository.addPromoCode` — you pass the code as a `String`.

| Field | Type | Description |
|-------|------|-------------|
| code | String? | The promo code (`promo_code`) |

---

## 10f. Loyalty and Kreds models

Every amount in these models is a server-verbatim decimal `String` (`"12.50"`). None of them carries a `…Value: Double` companion, so parse with `toDoubleOrNull()` before doing arithmetic. Point counts (`requestedCents`, `appliedCents`) are `Int` minor units and are safe to compute with directly.

### KredsQuoteRequest

Built internally by `getKredsQuote` and `getMokafaaQuote`.

| Field | Type | Description |
|-------|------|-------------|
| packageTypeId | Int | Package being quoted |
| loyaltyPointsAmount | Double? | Kreds value to apply |
| loyaltyProvider | String? | `kreds` or `mokafaa` |
| loyaltyPointsToUse | Int? | Mokafaa points to burn |

### KredsQuoteResponse

| Field | Type | Description |
|-------|------|-------------|
| packageTypeId | Int? | Package quoted |
| currency | CurrencyObject? | Order currency |
| preferredCurrency | CurrencyObject? | Customer's preferred currency |
| pricing | KredsQuotePricing? | Price breakdown. `null` when the API leaves it out |
| points | KredsQuotePoints | Points breakdown. Defaults to an empty breakdown |
| notices | List\<QuoteNotice\>? | Server-side warnings to surface to the user |

### QuoteNotice

| Field | Type | Description |
|-------|------|-------------|
| code | String | Machine-readable notice code |
| message | String | Human-readable text |

### KredsQuotePricing

| Field | Type | Description |
|-------|------|-------------|
| orderCurrency | KredsQuoteOrderCurrency? | Breakdown in the order's own currency. `null` when the API leaves it out |
| usd | KredsQuoteUsdPricing? | The same breakdown in USD |
| preferredCurrency | KredsQuotePreferredPricing? | Total in the customer's preferred currency |

### KredsQuoteOrderCurrency

| Field | Type | Description |
|-------|------|-------------|
| exchangeRateToUsd | String? | Rate used to reach USD, verbatim text |
| subtotal | String? | Before discounts, verbatim text |
| packageDiscount | String? | Package-level discount, verbatim text |
| promoDiscount | String? | Promo code discount, verbatim text |
| pointsApplied | String? | Value covered by points, verbatim text |
| total | String? | Amount payable, verbatim text |
| currency | CurrencyObject? | Currency these amounts are in |

### KredsQuoteUsdPricing

Same shape as `KredsQuoteOrderCurrency` without the exchange rate.

| Field | Type | Description |
|-------|------|-------------|
| subtotal | String? | Before discounts, verbatim text |
| packageDiscount | String? | Package-level discount, verbatim text |
| promoDiscount | String? | Promo code discount, verbatim text |
| pointsApplied | String? | Value covered by points, verbatim text |
| total | String? | Amount payable in USD, verbatim text |
| currency | CurrencyObject? | Currency, USD |

### KredsQuotePreferredPricing

| Field | Type | Description |
|-------|------|-------------|
| total | String? | Amount payable in the preferred currency, verbatim text |
| currency | CurrencyObject? | The preferred currency |

### KredsQuotePoints

| Field | Type | Description |
|-------|------|-------------|
| requestedCents | Int? | Points value the client asked to apply, in minor units |
| appliedCents | Int? | Points value actually applied, in minor units. May be lower than requested |
| appliedValue | KredsQuoteValue? | Applied value in the order currency |
| appliedValueUsd | KredsQuoteValue? | Applied value in USD |
| appliedValuePreferred | KredsQuoteValue? | Applied value in the preferred currency |

### KredsQuoteValue

| Field | Type | Description |
|-------|------|-------------|
| amount | String? | Verbatim decimal text |
| currency | CurrencyObject | Currency. Defaults to an empty `CurrencyObject` |

### LoyaltyPointsOriginal

The pre-conversion amount behind a `LoyaltyPointsDetail`.

| Field | Type | Description |
|-------|------|-------------|
| amountUSD | String | USD amount, verbatim text (`amount_usd`) |
| currency | CurrencyObject | Currency, USD |

### LoyaltyProvider

Not a model — a constant holder. `LoyaltyProvider.KREDS` is `"kreds"`, `LoyaltyProvider.MOKAFAA` is `"mokafaa"`. Use these for `PaymentRequest.loyaltyProvider`.

---

## 10g. Mokafaa models

### MokafaaOtpPurpose (Enum)

What `LoyaltyRepository.initiateMokafaaOtp` takes as `purpose`. The SDK sends `value`.

| Value | `value` | Meaning |
|-------|---------|---------|
| `ENROLLMENT` | `enrollment` | Enrol the customer in Mokafaa |
| `CHECKOUT` | `checkout` | Burn points on a purchase |

### MokafaaOtpInitiateRequest

Built internally by `initiateMokafaaOtp` from the `MokafaaOtpPurpose` you pass. Its one nested constant, `MokafaaOtpInitiateRequest.Platform.ANDROID`, is the default `platform`.

| Field | Type | Description |
|-------|------|-------------|
| purpose | String | `enrollment` or `checkout` |
| platform | String | `android` |

### MokafaaOtpInitiateResponse

| Field | Type | Description |
|-------|------|-------------|
| sessionId | String? | Session to pass to `validateMokafaaOtp`. `null` when the API leaves it out; there is then no session to validate |
| expiresAt | String? | When the session expires — drive your countdown from this, not a fixed timer |
| maskedPhoneNumber | String? | Masked number the SMS went to, for display |

### MokafaaOtpValidateRequest

Built internally by `validateMokafaaOtp`.

| Field | Type | Description |
|-------|------|-------------|
| sessionId | String | Session from `initiateMokafaaOtp` |
| otp | String | Code the customer entered |
| points | Int? | Points to burn. Required for checkout, omitted for enrollment |
| packageTypeId | Int? | Package the burn applies to |

### MokafaaOtpValidateResponse

Nested constants: `MokafaaOtpValidateResponse.Status.CONFIRMED` / `REVERSED` / `FAILED`.

| Field | Type | Description |
|-------|------|-------------|
| status | String | `confirmed`, `reversed` or `failed` |
| pointsRedeemed | Int? | Points actually burned |

### MokafaaEnrollment

Enrollment state on the customer profile (`Customer.mokafaaEnrollment`). Nested constants: `MokafaaEnrollment.State.COMPLETED` / `PENDING` / `EXPIRED` / `ELECTED` / `NOT_ELECTED`.

| Field | Type | Description |
|-------|------|-------------|
| state | String | One of the `State` constants |
| sessionExpiresAt | String? | When a pending enrollment session lapses |

### MokafaaElection

| Field | Type | Description |
|-------|------|-------------|
| elected | Boolean? | Whether the customer opted into Mokafaa at registration |

---

## 10h. Rewards, voucher and content models

### VisaRewardsIframeResponse

Returned by `VisaRewardsRepository.getIframe`.

| Field | Type | Description |
|-------|------|-------------|
| created | Boolean | Whether a new session was created |
| token | String? | Token to pass to `verify` |
| aliasId | String? | Alias identifier |
| iframeUrl | String? | URL to load in a WebView |
| correlationId | String? | Correlation ID for support |
| status | Int? | Status code |
| eligible | Boolean | Whether the customer is eligible |
| redeemed | Boolean | Whether the reward is already redeemed |

### VoucherRedeemRequest

Built internally by `VouchersRepository.redeemVoucher` — you pass the code as a `String`.

| Field | Type | Description |
|-------|------|-------------|
| voucherCode | String | The voucher code |

### GiftCardPreviewRequest

Built internally by `VouchersRepository.previewGiftCard` — you pass the PIN as a `String`.

| Field | Type | Description |
|-------|------|-------------|
| pin | String | The gift-card PIN |

### GiftCardRedeemRequest

Passed to `VouchersRepository.redeemGiftCard`. A signed-in customer sets only `pin`.

| Field | Type | Description |
|-------|------|-------------|
| pin | String | The gift-card PIN |
| firstName | String? | Guest only (`first_name`) |
| lastName | String? | Guest only (`last_name`) |
| email | String? | Guest only; the order and verification code go here |
| marketingOptIn | Boolean? | Guest only (`marketing_opt_in`) |
| acquisitionSource | String? | Defaults to `"gift-card"` (`acquisition_source`) |

### ThemeImage

| Field | Type | Description |
|-------|------|-------------|
| url | String | Image URL |
| accent | String? | Accent colour sampled from the image |

### DestinationFaqResponse

The full FAQ document for a destination. `FaqAndSupportRepository.fetchDestinationFaqs` returns just the `faqs` list.

| Field | Type | Description |
|-------|------|-------------|
| slug | String | Destination slug |
| name | String | Destination name |
| language | String | Language the FAQs are written in |
| faqs | List\<Faq\> | The questions and answers |

### Promo

One entry in the marketing carousel. Returned inside the list from `MarketingRepository.fetchPromos`.
Every field is optional or defaulted, so a promo missing a field still decodes.

| Field | Type | Description |
|-------|------|-------------|
| slug | String | Destination the promo links to; `""` when the API omits it |
| title | String | Promo title; `""` when the API omits it |
| color | String? | Background colour as a hex string, e.g. `#1E1E1E` |
| image | String? | Full-bleed promo image URL, kept as a `String` so a malformed one cannot fail the response |
| content | String? | Body copy |
| faqs | List\<PromoFaq\> | Questions and answers shown under the promo; empty when omitted |
| ctaHeading | String? | Heading above the call to action (`cta_heading`) |
| ctaText | String? | Call-to-action button label (`cta_text`) |
| faqHeading | String? | Heading above the FAQ list (`faq_heading`) |
| sliderImage | String? | Carousel thumbnail URL (`slider_image`) |
| sliderHeading | String? | Carousel headline (`slider_heading`) |
| sliderSubheading | String? | Carousel subheadline (`slider_subheading`) |

`destinationUrl` is a computed `String?` on top of `slug`: it trims the slug, gives back `null` when
nothing is left, and prefixes `https://` when the slug carries no scheme of its own.

### PromoFaq

| Field | Type | Description |
|-------|------|-------------|
| question | String | The question; `""` when the API omits it |
| answer | String | The answer; `""` when the API omits it |

### ContentDocument

Returned by `FaqAndSupportRepository.fetchTerms`, `fetchPrivacy` and `fetchFaqs`. A document is a title
plus an ordered tree: `blocks` are the renderable content at this level, `children` are the sections
below it.

| Field | Type | Description |
|-------|------|-------------|
| language | String | Language the server answered in |
| id | String? | Stable slug for the document |
| title | String? | Document title |
| description | String? | Short summary |
| updatedAt | String? | Verbatim "last updated" text, not a date |
| blocks | List\<ContentBlock\> | Content at the root of the document |
| children | List\<ContentNode\> | Sections, nested to any depth |

### ContentNode

A section of a document. Identical to `ContentDocument` without `language`.

| Field | Type | Description |
|-------|------|-------------|
| id | String? | Stable slug for the section |
| title | String? | Section heading |
| description | String? | Short summary |
| updatedAt | String? | Verbatim "last updated" text, not a date |
| blocks | List\<ContentBlock\> | Content in this section |
| children | List\<ContentNode\> | Subsections |

### ContentBlock

One renderable piece of a document. A sealed interface, so `when` over it exhaustively.

| Case | Payload | Description |
|------|---------|-------------|
| `ContentBlock.Heading` | `text: String` | A heading within a section |
| `ContentBlock.Paragraph` | `text: String` | A paragraph of body text |
| `ContentBlock.ListBlock` | `list: ContentList` | An ordered or unordered list |
| `ContentBlock.Unknown` | — | A block type this SDK version does not know |

`Unknown` is how the SDK stays forward compatible: when the backend adds a block type, older apps
decode it as `Unknown` and render the rest of the document instead of failing the whole read. Skip it,
or show nothing for it.

### ContentList

| Field | Type | Description |
|-------|------|-------------|
| ordered | Boolean | Whether the list is numbered |
| marker | ContentListMarker | Marker style for the items |
| items | List\<ContentListItem\> | The items |

### ContentListMarker (Enum)

| Case | JSON | Description |
|------|------|-------------|
| `DECIMAL` | `decimal` | 1. 2. 3. |
| `ALPHA` | `alpha` | a. b. c. |
| `BULLET` | `bullet` | • • • |

A marker the SDK does not recognise decodes as `BULLET` rather than failing the document.

### ContentListItem

| Field | Type | Description |
|-------|------|-------------|
| text | String | The item text |
| items | List\<ContentListItem\> | Nested items, to any depth |
| ordered | Boolean? | Overrides the parent list; `null` inherits |
| marker | ContentListMarker? | Overrides the parent list; `null` inherits `BULLET` |

### Author

| Field | Type | Description |
|-------|------|-------------|
| name | String? | Reviewer name |
| location | String? | Reviewer location |

### Stats

| Field | Type | Description |
|-------|------|-------------|
| company | CompanyStats? | Company-wide totals |
| ratings | Ratings? | Per-star counts |

### CompanyStats

| Field | Type | Description |
|-------|------|-------------|
| reviewCount | Int | Total reviews |
| averageRating | String | Average rating as verbatim text, not a number |

### Ratings

| Field | Type | Description |
|-------|------|-------------|
| four | Int? | Number of 4-star reviews (JSON key `"4"`) |
| five | Int? | Number of 5-star reviews (JSON key `"5"`) |

---

## 10i. Error models

### ApiErrorResponse

The standard error body. The SDK parses it for you and surfaces the text as an exception message; you rarely decode it yourself.

| Field | Type | Description |
|-------|------|-------------|
| detail | String? | Detail message |
| error | String? | Error code |
| message | String? | Human-readable message |
| code | String? | Machine-readable code, surfaced as `SdkError.apiCode` |

### IframeRequest

Vendor payload for an iframe session. Built internally.

| Field | Type | Description |
|-------|------|-------------|
| vendor | String? | Vendor identifier |

---

## Support

Questions, credentials and environment access: your eSimplified contact. Bugs in the SDK itself: open an issue on the [repository](https://github.com/eSimplified/esimplified-android-sdk/issues), and include the `SdkError` subclass and message you hit — for a `DecodingError` the `cause` names the field that broke.
