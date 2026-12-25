<#
.SYNOPSIS
    Idempotent development-only account seeding script for LedgerX.

.DESCRIPTION
    Seeds local demonstration accounts strictly through LedgerX REST APIs:
      - Verifies the bootstrapped ADMIN account (created by AdminBootstrapRunner).
      - Registers two CUSTOMER accounts for P2P testing (or logs in if already registered).
      - Registers one MERCHANT account, creates its business profile, and approves it via ADMIN API.
      - Credits each CUSTOMER wallet with simulated INR (default 10000.00) via the deposit API
        using both a persistent description marker AND a deterministic Idempotency-Key.

    Safety guarantees:
      - Refuses non-loopback URLs and prod profiles.
      - Reads credentials ONLY from environment variables or a Git-ignored local env file.
      - Never inserts directly into PostgreSQL or bypasses the double-entry ledger.
      - Never prints passwords, JWT access tokens, or cookie values.

.PARAMETER BaseUrl
    Local LedgerX backend base URL (default: http://localhost:8080).

.PARAMETER ConfigFile
    Path to a Git-ignored KEY=VALUE file (default: scripts/dev-accounts.local.env).
#>
[CmdletBinding()]
param(
    [string]$BaseUrl = "http://localhost:8080",
    [string]$ConfigFile = ""
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

# Keep script strictly anchored to repo root regardless of caller working directory.
$RepoRoot = Split-Path -Parent $PSScriptRoot
if ([string]::IsNullOrWhiteSpace($ConfigFile)) {
    $ConfigFile = Join-Path $PSScriptRoot "dev-accounts.local.env"
}

$SeedDepositMarker = "DEV_SEED_INITIAL_FUNDING"

function Write-Step {
    param([string]$Message)
    Write-Host "[LedgerX Seed] $Message" -ForegroundColor Cyan
}

function Write-Ok {
    param([string]$Message)
    Write-Host "  [OK] $Message" -ForegroundColor Green
}

function Write-Skip {
    param([string]$Message)
    Write-Host "  [SKIP] $Message" -ForegroundColor Yellow
}

function Write-Fail {
    param([string]$Message)
    Write-Host "  [FAIL] $Message" -ForegroundColor Red
}

function Import-EnvFile {
    param([string]$Path)
    if (-not (Test-Path -LiteralPath $Path)) {
        return $false
    }
    foreach ($rawLine in (Get-Content -LiteralPath $Path)) {
        $line = $rawLine.Trim()
        if ($line.Length -eq 0 -or $line.StartsWith("#")) {
            continue
        }
        $eqIndex = $line.IndexOf("=")
        if ($eqIndex -lt 1) {
            continue
        }
        $key = $line.Substring(0, $eqIndex).Trim()
        $val = $line.Substring($eqIndex + 1).Trim()
        if (($val.StartsWith('"') -and $val.EndsWith('"')) -or ($val.StartsWith("'") -and $val.EndsWith("'"))) {
            if ($val.Length -ge 2) {
                $val = $val.Substring(1, $val.Length - 2)
            }
        }
        # Existing process environment variables always take precedence.
        $existing = [Environment]::GetEnvironmentVariable($key, "Process")
        if ([string]::IsNullOrEmpty($existing)) {
            [Environment]::SetEnvironmentVariable($key, $val, "Process")
        }
    }
    return $true
}

function Get-ConfigValue {
    param(
        [string[]]$Names,
        [string]$Default = "",
        [switch]$Required
    )
    foreach ($name in $Names) {
        $val = [Environment]::GetEnvironmentVariable($name, "Process")
        if (-not [string]::IsNullOrWhiteSpace($val)) {
            return $val.Trim()
        }
    }
    if ($Required) {
        $label = $Names -join " or "
        throw "Missing required configuration variable: $label. Set it as an environment variable or in $ConfigFile."
    }
    return $Default
}

function Assert-LocalDevelopment {
    param([string]$Url)

    $springProfile = [Environment]::GetEnvironmentVariable("SPRING_PROFILES_ACTIVE", "Process")
    if (-not [string]::IsNullOrWhiteSpace($springProfile) -and ($springProfile -split "," | ForEach-Object { $_.Trim().ToLowerInvariant() }) -contains "prod") {
        throw "Refusing to run: SPRING_PROFILES_ACTIVE includes 'prod'."
    }
    $appEnv = [Environment]::GetEnvironmentVariable("APP_ENV", "Process")
    if (-not [string]::IsNullOrWhiteSpace($appEnv) -and $appEnv.Trim().ToLowerInvariant() -in @("prod", "production", "staging")) {
        throw "Refusing to run: APP_ENV='$appEnv' is not a local development environment."
    }

    $parsed = $null
    if (-not [Uri]::TryCreate($Url, [UriKind]::Absolute, [ref]$parsed)) {
        throw "Invalid BaseUrl: '$Url'. Expected http://localhost:<port>."
    }
    if ($parsed.Scheme -notin @("http", "https")) {
        throw "Unsupported URL scheme '$($parsed.Scheme)'. Use http://localhost:<port>."
    }
    $hostName = $parsed.Host.ToLowerInvariant()
    if ($hostName -notin @("localhost", "127.0.0.1", "::1", "[::1]")) {
        throw "Safety guard blocked execution: '$Url' is not a loopback address (localhost / 127.0.0.1 / ::1)."
    }
}

function Read-HttpErrorBody {
    param($Exception)
    try {
        if ($Exception.ErrorDetails -and -not [string]::IsNullOrWhiteSpace($Exception.ErrorDetails.Message)) {
            return $Exception.ErrorDetails.Message
        }
    } catch {}
    try {
        $resp = $Exception.Exception.Response
        if ($null -ne $resp -and $resp -is [System.Net.HttpWebResponse]) {
            $stream = $resp.GetResponseStream()
            if ($null -ne $stream) {
                $reader = New-Object System.IO.StreamReader($stream)
                try {
                    return $reader.ReadToEnd()
                } finally {
                    $reader.Dispose()
                }
            }
        }
    } catch {}
    return $null
}

function Get-HttpStatusCode {
    param($Exception)
    try {
        $resp = $Exception.Exception.Response
        if ($null -ne $resp) {
            return [int]$resp.StatusCode
        }
    } catch {}
    return 0
}

function Invoke-LedgerXApi {
    param(
        [string]$Method,
        [string]$Url,
        [object]$Body = $null,
        [string]$AccessToken = "",
        [hashtable]$ExtraHeaders = @{}
    )

    $headers = @{
        "Accept" = "application/json"
    }
    if (-not [string]::IsNullOrWhiteSpace($AccessToken)) {
        $headers["Authorization"] = "Bearer $AccessToken"
    }
    foreach ($k in $ExtraHeaders.Keys) {
        $headers[$k] = [string]$ExtraHeaders[$k]
    }

    $params = @{
        Method          = $Method
        Uri             = $Url
        Headers         = $headers
        UseBasicParsing = $true
        TimeoutSec      = 20
    }
    if ($null -ne $Body) {
        $params["ContentType"] = "application/json; charset=utf-8"
        $params["Body"] = ($Body | ConvertTo-Json -Depth 6 -Compress)
    }

    try {
        $data = Invoke-RestMethod @params
        return [PSCustomObject]@{
            Ok          = $true
            StatusCode  = 200
            Data        = $data
            ErrorCode   = $null
            ErrorDetail = $null
        }
    } catch {
        $status = Get-HttpStatusCode -Exception $_
        $rawErr = Read-HttpErrorBody -Exception $_
        $errCode = $null
        $errDetail = "HTTP request failed."

        if (-not [string]::IsNullOrWhiteSpace($rawErr)) {
            try {
                $parsedErr = $rawErr | ConvertFrom-Json
                if ($parsedErr.PSObject.Properties["errorCode"]) {
                    $errCode = [string]$parsedErr.errorCode
                }
                if ($parsedErr.PSObject.Properties["detail"] -and -not [string]::IsNullOrWhiteSpace([string]$parsedErr.detail)) {
                    $errDetail = [string]$parsedErr.detail
                } elseif ($parsedErr.PSObject.Properties["title"] -and -not [string]::IsNullOrWhiteSpace([string]$parsedErr.title)) {
                    $errDetail = [string]$parsedErr.title
                }
                if ($parsedErr.PSObject.Properties["fieldErrors"] -and $null -ne $parsedErr.fieldErrors) {
                    $fieldMsgs = @()
                    foreach ($prop in $parsedErr.fieldErrors.PSObject.Properties) {
                        $fieldMsgs += "$($prop.Name): $($prop.Value)"
                    }
                    if ($fieldMsgs.Count -gt 0) {
                        $errDetail = "$errDetail ($($fieldMsgs -join '; '))"
                    }
                }
            } catch {
                $errDetail = "HTTP $status response error."
            }
        } elseif ($status -eq 0) {
            $errDetail = $_.Exception.Message
        } else {
            $errDetail = "HTTP $status"
        }

        return [PSCustomObject]@{
            Ok          = $false
            StatusCode  = $status
            Data        = $null
            ErrorCode   = $errCode
            ErrorDetail = $errDetail
        }
    }
}

function Test-BackendHealth {
    param([string]$RootUrl)
    $healthUrl = "$($RootUrl.TrimEnd('/'))/actuator/health"
    $res = Invoke-LedgerXApi -Method "GET" -Url $healthUrl
    if (-not $res.Ok -or $null -eq $res.Data -or [string]$res.Data.status -ne "UP") {
        throw "LedgerX backend is not healthy at $healthUrl ($($res.ErrorDetail)). Start PostgreSQL and the backend (profile: dev) first."
    }
}

function Register-OrLogin {
    param(
        [string]$ApiBase,
        [string]$FullName,
        [string]$Email,
        [string]$MobileNumber,
        [string]$Password,
        [string]$AccountType
    )

    $regRes = Invoke-LedgerXApi -Method "POST" -Url "$ApiBase/auth/register" -Body @{
        fullName     = $FullName
        email        = $Email
        mobileNumber = $MobileNumber
        password     = $Password
        accountType  = $AccountType
    }

    if ($regRes.Ok) {
        return [PSCustomObject]@{
            Status      = "CREATED"
            AccessToken = [string]$regRes.Data.accessToken
            WalletCode  = [string]$regRes.Data.walletCode
            Role        = [string]$regRes.Data.role
            Email       = [string]$regRes.Data.email
        }
    }

    if ($regRes.StatusCode -eq 409) {
        $loginRes = Invoke-LedgerXApi -Method "POST" -Url "$ApiBase/auth/login" -Body @{
            email    = $Email
            password = $Password
        }
        if (-not $loginRes.Ok) {
            throw "Account '$Email' already exists, but login failed ($($loginRes.ErrorCode): $($loginRes.ErrorDetail)). Verify configured password matches the existing account."
        }
        $actualRole = [string]$loginRes.Data.role
        if ($actualRole -ne $AccountType) {
            throw "Account '$Email' exists with role '$actualRole' instead of expected '$AccountType'."
        }
        return [PSCustomObject]@{
            Status      = "EXISTS"
            AccessToken = [string]$loginRes.Data.accessToken
            WalletCode  = [string]$loginRes.Data.walletCode
            Role        = $actualRole
            Email       = [string]$loginRes.Data.email
        }
    }

    throw "Failed to register '$Email' ($($regRes.StatusCode) $($regRes.ErrorCode): $($regRes.ErrorDetail))."
}

function Test-SeedDepositExists {
    param(
        [string]$ApiBase,
        [string]$AccessToken,
        [string]$Marker
    )

    $page = 0
    while ($page -lt 20) {
        $txRes = Invoke-LedgerXApi -Method "GET" -Url "$ApiBase/transactions?type=DEPOSIT&status=SUCCESS&page=$page&size=50" -AccessToken $AccessToken
        if (-not $txRes.Ok) {
            throw "Failed to inspect existing deposits ($($txRes.StatusCode) $($txRes.ErrorCode): $($txRes.ErrorDetail))."
        }
        foreach ($tx in @($txRes.Data.content)) {
            if ($null -ne $tx -and $tx.PSObject.Properties["description"] -and [string]$tx.description -eq $Marker) {
                return [string]$tx.reference
            }
        }
        if ($txRes.Data.last -eq $true -or @($txRes.Data.content).Count -eq 0) {
            break
        }
        $page++
    }
    return $null
}

function Invoke-IdempotentSeedDeposit {
    param(
        [string]$ApiBase,
        [string]$AccessToken,
        [string]$AccountTag,
        [decimal]$AmountDecimal
    )

    $existingRef = Test-SeedDepositExists -ApiBase $ApiBase -AccessToken $AccessToken -Marker $SeedDepositMarker
    if (-not [string]::IsNullOrWhiteSpace($existingRef)) {
        return [PSCustomObject]@{
            Status    = "SKIPPED (exists)"
            Reference = $existingRef
        }
    }

    $formattedAmount = $AmountDecimal.ToString("0.00", [System.Globalization.CultureInfo]::InvariantCulture)
    $amountKeyPart = $formattedAmount.Replace(".", "_")
    $idempotencyKey = "seed-dev-deposit-$AccountTag-$amountKeyPart"

    $depRes = Invoke-LedgerXApi -Method "POST" -Url "$ApiBase/deposits" -AccessToken $AccessToken -ExtraHeaders @{
        "Idempotency-Key" = $idempotencyKey
    } -Body @{
        amount      = $formattedAmount
        description = $SeedDepositMarker
    }

    if (-not $depRes.Ok) {
        throw "Deposit failed for $AccountTag ($($depRes.StatusCode) $($depRes.ErrorCode): $($depRes.ErrorDetail))."
    }

    return [PSCustomObject]@{
        Status    = "FUNDED (+INR $formattedAmount)"
        Reference = [string]$depRes.Data.reference
    }
}

function Get-WalletSummary {
    param(
        [string]$ApiBase,
        [string]$AccessToken
    )
    $wRes = Invoke-LedgerXApi -Method "GET" -Url "$ApiBase/wallets/me" -AccessToken $AccessToken
    if (-not $wRes.Ok) {
        throw "Failed to fetch wallet ($($wRes.StatusCode) $($wRes.ErrorCode): $($wRes.ErrorDetail))."
    }
    return $wRes.Data
}

# --- Main ---
$NormalizedBaseUrl = $BaseUrl.TrimEnd("/")
$ApiBase = "$NormalizedBaseUrl/api/v1"
$SummaryRows = @()

$adminToken = ""
$cust1Token = ""
$cust2Token = ""
$merchantToken = ""

try {
    Write-Step "Checking local development safety guards..."
    Assert-LocalDevelopment -Url $NormalizedBaseUrl
    Write-Ok "Target verified as loopback dev URL: $NormalizedBaseUrl"

    $loadedCustom = Import-EnvFile -Path $ConfigFile
    $loadedRootEnv = Import-EnvFile -Path (Join-Path $RepoRoot ".env")
    if ($loadedCustom) {
        Write-Ok "Loaded local seed configuration from $ConfigFile"
    } elseif ($loadedRootEnv) {
        Write-Ok "Loaded configuration from repository .env"
    } else {
        Write-Skip "No local env file found; reading credentials from process environment variables."
    }

    # Load all required config up front (fail fast before touching any API).
    $adminEmail    = Get-ConfigValue -Names @("SEED_ADMIN_EMAIL", "ADMIN_BOOTSTRAP_EMAIL") -Required
    $adminPassword = Get-ConfigValue -Names @("SEED_ADMIN_PASSWORD", "ADMIN_BOOTSTRAP_PASSWORD") -Required

    $cust1Name     = Get-ConfigValue -Names @("SEED_CUSTOMER1_NAME") -Default "Aarav Sharma"
    $cust1Email    = Get-ConfigValue -Names @("SEED_CUSTOMER1_EMAIL") -Required
    $cust1Mobile   = Get-ConfigValue -Names @("SEED_CUSTOMER1_MOBILE") -Required
    $cust1Password = Get-ConfigValue -Names @("SEED_CUSTOMER1_PASSWORD") -Required

    $cust2Name     = Get-ConfigValue -Names @("SEED_CUSTOMER2_NAME") -Default "Priya Patel"
    $cust2Email    = Get-ConfigValue -Names @("SEED_CUSTOMER2_EMAIL") -Required
    $cust2Mobile   = Get-ConfigValue -Names @("SEED_CUSTOMER2_MOBILE") -Required
    $cust2Password = Get-ConfigValue -Names @("SEED_CUSTOMER2_PASSWORD") -Required

    $merchantOwnerName = Get-ConfigValue -Names @("SEED_MERCHANT_NAME") -Default "Coffee House Owner"
    $merchantEmail     = Get-ConfigValue -Names @("SEED_MERCHANT_EMAIL") -Required
    $merchantMobile    = Get-ConfigValue -Names @("SEED_MERCHANT_MOBILE") -Required
    $merchantPassword  = Get-ConfigValue -Names @("SEED_MERCHANT_PASSWORD") -Required
    $merchantBizName   = Get-ConfigValue -Names @("SEED_MERCHANT_BUSINESS_NAME") -Default "Brew Craft Coffee"
    $merchantCategory  = Get-ConfigValue -Names @("SEED_MERCHANT_CATEGORY") -Default "FOOD_BEVERAGE"

    $rawDeposit = Get-ConfigValue -Names @("SEED_DEPOSIT_AMOUNT") -Default "10000.00"
    $depositAmount = [decimal]0
    if (-not [decimal]::TryParse($rawDeposit, [System.Globalization.NumberStyles]::Number, [System.Globalization.CultureInfo]::InvariantCulture, [ref]$depositAmount) -or $depositAmount -le 0) {
        throw "Invalid SEED_DEPOSIT_AMOUNT '$rawDeposit'. Provide a positive INR amount such as 10000.00."
    }

    # Pre-flight validation (never prints password values)
    $pwChecks = @(
        @{ Label = "Customer 1 password"; Value = $cust1Password },
        @{ Label = "Customer 2 password"; Value = $cust2Password },
        @{ Label = "Merchant password";   Value = $merchantPassword }
    )
    foreach ($check in $pwChecks) {
        $len = $check.Value.Length
        if ($len -lt 10 -or $len -gt 72) {
            throw "$($check.Label) must be between 10 and 72 characters (current length: $len). Update your environment variable or $ConfigFile."
        }
    }
    $mobileChecks = @(
        @{ Label = "Customer 1 mobile"; Value = $cust1Mobile },
        @{ Label = "Customer 2 mobile"; Value = $cust2Mobile },
        @{ Label = "Merchant mobile";   Value = $merchantMobile }
    )
    foreach ($check in $mobileChecks) {
        if ($check.Value -notmatch '^[6-9][0-9]{9}$') {
            throw "$($check.Label) must be a valid 10-digit Indian mobile number starting with 6-9."
        }
    }

    Write-Step "Checking backend health..."
    Test-BackendHealth -RootUrl $NormalizedBaseUrl
    Write-Ok "Backend health is UP."

    # 1. Authenticate bootstrapped ADMIN (never created directly by script).
    Write-Step "Authenticating bootstrapped ADMIN ($adminEmail)..."
    $adminLogin = Invoke-LedgerXApi -Method "POST" -Url "$ApiBase/auth/login" -Body @{
        email    = $adminEmail
        password = $adminPassword
    }
    if (-not $adminLogin.Ok) {
        throw "ADMIN login failed ($($adminLogin.StatusCode) $($adminLogin.ErrorCode): $($adminLogin.ErrorDetail)). Ensure the backend was started with ADMIN_BOOTSTRAP_ENABLED=true and matching ADMIN_BOOTSTRAP_* variables."
    }
    if ([string]$adminLogin.Data.role -ne "ADMIN") {
        throw "Configured admin account '$adminEmail' does not have role ADMIN."
    }
    $adminToken = [string]$adminLogin.Data.accessToken
    Write-Ok "ADMIN authenticated."
    $SummaryRows += [PSCustomObject]@{
        Role           = "ADMIN"
        Email          = $adminEmail
        Account        = "VERIFIED"
        WalletCode     = "N/A"
        MerchantCode   = "N/A"
        MerchantStatus = "N/A"
        Deposit        = "N/A"
        BalanceINR     = "N/A"
    }

    # 2. Seed Customer 1
    Write-Step "Seeding Customer 1 ($cust1Email)..."
    $cust1 = Register-OrLogin -ApiBase $ApiBase -FullName $cust1Name -Email $cust1Email -MobileNumber $cust1Mobile -Password $cust1Password -AccountType "CUSTOMER"
    $cust1Token = $cust1.AccessToken
    $cust1Dep = Invoke-IdempotentSeedDeposit -ApiBase $ApiBase -AccessToken $cust1Token -AccountTag "customer1" -AmountDecimal $depositAmount
    $cust1Wallet = Get-WalletSummary -ApiBase $ApiBase -AccessToken $cust1Token
    Write-Ok "Customer 1: $($cust1.Status) | Wallet: $($cust1Wallet.walletCode) | Deposit: $($cust1Dep.Status) | Balance: INR $($cust1Wallet.balance)"
    $SummaryRows += [PSCustomObject]@{
        Role           = "CUSTOMER"
        Email          = $cust1Email
        Account        = $cust1.Status
        WalletCode     = [string]$cust1Wallet.walletCode
        MerchantCode   = "N/A"
        MerchantStatus = "N/A"
        Deposit        = "$($cust1Dep.Status) ($($cust1Dep.Reference))"
        BalanceINR     = [string]$cust1Wallet.balance
    }

    # 3. Seed Customer 2
    Write-Step "Seeding Customer 2 ($cust2Email)..."
    $cust2 = Register-OrLogin -ApiBase $ApiBase -FullName $cust2Name -Email $cust2Email -MobileNumber $cust2Mobile -Password $cust2Password -AccountType "CUSTOMER"
    $cust2Token = $cust2.AccessToken
    $cust2Dep = Invoke-IdempotentSeedDeposit -ApiBase $ApiBase -AccessToken $cust2Token -AccountTag "customer2" -AmountDecimal $depositAmount
    $cust2Wallet = Get-WalletSummary -ApiBase $ApiBase -AccessToken $cust2Token
    Write-Ok "Customer 2: $($cust2.Status) | Wallet: $($cust2Wallet.walletCode) | Deposit: $($cust2Dep.Status) | Balance: INR $($cust2Wallet.balance)"
    $SummaryRows += [PSCustomObject]@{
        Role           = "CUSTOMER"
        Email          = $cust2Email
        Account        = $cust2.Status
        WalletCode     = [string]$cust2Wallet.walletCode
        MerchantCode   = "N/A"
        MerchantStatus = "N/A"
        Deposit        = "$($cust2Dep.Status) ($($cust2Dep.Reference))"
        BalanceINR     = [string]$cust2Wallet.balance
    }

    # 4. Seed Merchant + Profile + Admin Approval
    Write-Step "Seeding Merchant ($merchantEmail)..."
    $merchant = Register-OrLogin -ApiBase $ApiBase -FullName $merchantOwnerName -Email $merchantEmail -MobileNumber $merchantMobile -Password $merchantPassword -AccountType "MERCHANT"
    $merchantToken = $merchant.AccessToken

    $mRes = Invoke-LedgerXApi -Method "GET" -Url "$ApiBase/merchants/me" -AccessToken $merchantToken
    $merchantProfile = $null
    if ($mRes.Ok) {
        $merchantProfile = $mRes.Data
        Write-Skip "Merchant profile already exists ($($merchantProfile.merchantCode))."
    } elseif ($mRes.StatusCode -eq 404) {
        $createProfile = Invoke-LedgerXApi -Method "POST" -Url "$ApiBase/merchants/profile" -AccessToken $merchantToken -Body @{
            businessName     = $merchantBizName
            businessCategory = $merchantCategory
        }
        if (-not $createProfile.Ok) {
            throw "Failed to create merchant profile ($($createProfile.StatusCode) $($createProfile.ErrorCode): $($createProfile.ErrorDetail))."
        }
        $merchantProfile = $createProfile.Data
        Write-Ok "Created merchant profile ($($merchantProfile.merchantCode))."
    } else {
        throw "Failed to query merchant profile ($($mRes.StatusCode) $($mRes.ErrorCode): $($mRes.ErrorDetail))."
    }

    $merchantCode = [string]$merchantProfile.merchantCode
    $approvalStatus = [string]$merchantProfile.approvalStatus
    if ($approvalStatus -ne "ACTIVE") {
        Write-Step "Approving merchant $merchantCode as ADMIN..."
        $approveRes = Invoke-LedgerXApi -Method "POST" -Url "$ApiBase/admin/merchants/$merchantCode/approve" -AccessToken $adminToken -Body @{
            reason = "Approved via local dev seeding script"
        }
        if (-not $approveRes.Ok) {
            throw "Merchant approval failed ($($approveRes.StatusCode) $($approveRes.ErrorCode): $($approveRes.ErrorDetail))."
        }
        $approvalStatus = [string]$approveRes.Data.approvalStatus
        Write-Ok "Merchant $merchantCode approved (status: $approvalStatus)."
    } else {
        Write-Skip "Merchant $merchantCode is already ACTIVE."
    }

    $merchantWallet = Get-WalletSummary -ApiBase $ApiBase -AccessToken $merchantToken
    $SummaryRows += [PSCustomObject]@{
        Role           = "MERCHANT"
        Email          = $merchantEmail
        Account        = $merchant.Status
        WalletCode     = [string]$merchantWallet.walletCode
        MerchantCode   = $merchantCode
        MerchantStatus = $approvalStatus
        Deposit        = "N/A"
        BalanceINR     = [string]$merchantWallet.balance
    }

    Write-Host ""
    Write-Host "=== LedgerX Dev Seed Summary ===" -ForegroundColor Green
    $SummaryRows | Format-Table -AutoSize
    Write-Host "No passwords or tokens were logged. Credentials remain in your environment or Git-ignored config file." -ForegroundColor DarkGray
    exit 0
} catch {
    Write-Fail $_.Exception.Message
    exit 1
} finally {
    # Clear sensitive in-memory values before exiting.
    $adminToken = $null
    $cust1Token = $null
    $cust2Token = $null
    $merchantToken = $null
    $adminPassword = $null
    $cust1Password = $null
    $cust2Password = $null
    $merchantPassword = $null
}
