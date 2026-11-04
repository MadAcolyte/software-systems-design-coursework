[CmdletBinding()]
param(
    [string]$Config = '.mvp-local/mvp.psd1',
    [switch]$PreferEnvironment,
    [ValidateRange(1,600)][int]$ReadyTimeoutSeconds = 90,
    [switch]$SkipBuild,
    [switch]$PrepareDemo,
    [switch]$PrepareRecipient,
    [switch]$CheckGemini,
    [ValidateRange(1,[long]::MaxValue)][long]$DemoAiFaultResultId
)

$ErrorActionPreference = 'Stop'
$backend = $null
$client = $null
$exitCode = 1
$savedEnvironment = @{}
$logCopies = [Collections.Generic.List[object]]::new()
$ownedProcesses = [Collections.Generic.List[object]]::new()
Push-Location $PSScriptRoot
try {
    if (-not ('MvpLogPump' -as [type])) {
        Add-Type @'
using System.IO;
using System.Threading.Tasks;
public static class MvpLogPump {
    public static Task Copy(Stream source, Stream destination) {
        return Task.Run(() => source.CopyTo(destination));
    }
}
'@
    }
    function Set-MvpEnvironment([string]$Name, [string]$Value) {
        if (-not $savedEnvironment.ContainsKey($Name)) {
            $savedEnvironment[$Name] = [Environment]::GetEnvironmentVariable($Name, 'Process')
        }
        [Environment]::SetEnvironmentVariable($Name, $Value, 'Process')
    }
    function Require-Setting([string]$Name) {
        $value = [Environment]::GetEnvironmentVariable($Name, 'Process')
        if ([string]::IsNullOrWhiteSpace($value) -or $value -match '<|REPLACE_') {
            if ($PreferEnvironment) { throw "Set $Name in the environment or $Config (see config examples)." }
            throw "Configure $Name in $Config (see config examples)."
        }
        return $value
    }
    function Request-PrivateSetting([string]$Name, [string]$Prompt) {
        $currentValue = [Environment]::GetEnvironmentVariable($Name, 'Process')
        if (-not [string]::IsNullOrWhiteSpace($currentValue) -and $currentValue -notmatch '<|REPLACE_') { return }
        $secret = Read-Host $Prompt -AsSecureString
        try {
            $value = [Net.NetworkCredential]::new('', $secret).Password
            if ([string]::IsNullOrWhiteSpace($value)) { throw "$Name cannot be empty." }
            Set-MvpEnvironment $Name $value
        } finally { $secret.Dispose() }
    }
    function Invoke-MvpMaven([string[]]$Arguments, [string]$LogName) {
        # Windows PowerShell wraps native stderr as error records. Maven/test logs
        # on stderr are diagnostic output; only the process exit code signals failure.
        $previousPreference = $ErrorActionPreference
        try {
            $ErrorActionPreference = 'Continue'
            & .\mvnw.cmd @Arguments *> (Join-Path $logDirectory $LogName)
            return $LASTEXITCODE
        } finally {
            $ErrorActionPreference = $previousPreference
        }
    }
    function Start-MvpJava([string[]]$Arguments, [string]$LogName) {
        # Arguments are generated here, never shell commands. Quote Windows paths with spaces.
        $quoted = $Arguments | ForEach-Object {
            if ($_ -match '["\r\n]') { throw 'Invalid quote or newline in launch argument.' }
            '"' + $_ + '"'
        }
        # CreateNoWindow is the .NET equivalent of a hidden helper. Inherit the native
        # environment without Start-Process rebuilding a case-sensitive IDE PATH dictionary.
        $info = [Diagnostics.ProcessStartInfo]::new()
        $info.FileName = $java
        $info.Arguments = $quoted -join ' '
        $info.WorkingDirectory = $PSScriptRoot
        $info.UseShellExecute = $false
        $info.CreateNoWindow = $true
        $info.RedirectStandardOutput = $true
        $info.RedirectStandardError = $true
        $process = [Diagnostics.Process]::new()
        $process.StartInfo = $info
        $null = $process.Start()
        $ownedProcesses.Add($process)
        foreach ($entry in @(@($process.StandardOutput, "$LogName.log"), @($process.StandardError, "$LogName.err.log"))) {
            $stream = [IO.File]::Open((Join-Path $logDirectory $entry[1]), [IO.FileMode]::Create, [IO.FileAccess]::Write, [IO.FileShare]::Read)
            $logCopies.Add(@{ Task = [MvpLogPump]::Copy($entry[0].BaseStream, $stream); Stream = $stream })
        }
        return $process
    }
    function Stop-OwnedProcess($Process) {
        if ($null -ne $Process -and -not $Process.HasExited) {
            # The retained Process handle identifies our live root; never search by image name/port.
            # Both roots are direct JVMs; no Maven/cmd process or helper child is started.
            $Process.Kill()
            $Process.WaitForExit(10000) | Out-Null
            if (-not $Process.HasExited) { throw "Could not stop owned process $($Process.Id)." }
        }
    }

    $jdk = $env:JAVA_HOME
    if (-not $jdk) {
        $javaCommand = Get-Command javac.exe -ErrorAction SilentlyContinue
        if ($javaCommand) { $jdk = Split-Path (Split-Path $javaCommand.Source) }
    }
    if (-not $jdk -or -not (Test-Path -LiteralPath (Join-Path $jdk 'bin/javac.exe'))) {
        throw 'Install JDK 21 and set JAVA_HOME to its directory.'
    }
    $java = Join-Path $jdk 'bin/java.exe'
    $jdkVersion = & (Join-Path $jdk 'bin/javac.exe') -version 2>&1
    if ($LASTEXITCODE -ne 0 -or "$jdkVersion" -notmatch '^javac 21(?:\.|$)') { throw 'JDK 21 is required; check JAVA_HOME.' }
    Set-MvpEnvironment 'JAVA_HOME' $jdk
    if (-not $env:MAVEN_USER_HOME) {
        $profileDirectory = $env:USERPROFILE
        if (-not $profileDirectory) { $profileDirectory = [Environment]::GetFolderPath('UserProfile') }
        if (-not $profileDirectory) { throw 'Set MAVEN_USER_HOME to your Maven cache directory.' }
        Set-MvpEnvironment 'MAVEN_USER_HOME' (Join-Path $profileDirectory '.m2')
    }
    # Maven's JVM may report a service-profile home in an IDE terminal. Use the user's cache explicitly.
    $repositoryOption = '-Dmaven.repo.local=' + (Join-Path $env:MAVEN_USER_HOME 'repository')
    $settings = @{}
    if (Test-Path -LiteralPath $Config) {
        $settings = Import-PowerShellDataFile -LiteralPath $Config
    } elseif (-not $PreferEnvironment) {
        throw "Missing configuration $Config. Copy config/mvp.fake.example.psd1 or config/mvp.real.example.psd1 there and edit it."
    }
    foreach ($key in $settings.Keys) {
        if ($key -notmatch '^[A-Z][A-Z0-9_]*$') { throw "Invalid configuration key $key." }
        $inheritedValue = [Environment]::GetEnvironmentVariable($key, 'Process')
        if ($PreferEnvironment -and -not [string]::IsNullOrWhiteSpace($inheritedValue)) { continue }
        Set-MvpEnvironment $key ([string]$settings[$key])
    }
    $mode = Require-Setting 'MVP_PROVIDER_MODE'
    if ($CheckGemini -and ($mode -ne 'real' -or $SkipBuild)) {
        throw 'CheckGemini requires real mode and a build; omit -SkipBuild.'
    }
    if ($PrepareRecipient) {
        if ($SkipBuild) { throw 'PrepareRecipient requires a build; omit -SkipBuild.' }
        $null = Require-Setting 'MVP_TEST_RECIPIENT'
    }
    if ($mode -notin @('fake','real')) { throw 'MVP_PROVIDER_MODE must be fake or real.' }
    $dbUrl = Require-Setting 'MVP_DB_URL'
    if ($dbUrl -notmatch '^jdbc:(mysql|mariadb)://[a-zA-Z0-9.-]+(?::[0-9]+)?/phishing_mvp$') {
        throw 'MVP_DB_URL must select the dedicated phishing_mvp MySQL/MariaDB schema without URL options.'
    }
    # Start a known local database when needed; an external database is managed separately.
    $dbUrl -match '^jdbc:(?<engine>mysql|mariadb)://(?<host>[a-zA-Z0-9.-]+)(?::(?<port>[0-9]+))?/phishing_mvp$' | Out-Null
    $databaseHost = $Matches.host
    $databasePort = if ($Matches.port) { [int]$Matches.port } else { 3306 }
    function Test-MvpDatabasePort {
        $connection = [Net.Sockets.TcpClient]::new()
        try { return $connection.ConnectAsync($databaseHost, $databasePort).Wait(500) -and $connection.Connected }
        catch { return $false }
        finally { $connection.Dispose() }
    }
    if (-not (Test-MvpDatabasePort)) {
        $portableServer = Join-Path $PSScriptRoot '.mvp-local/mariadb-11.4.10-winx64/bin/mariadbd.exe'
        $portableConfig = Join-Path $PSScriptRoot '.mvp-local/mariadb.ini'
        if ($databaseHost -in @('127.0.0.1', 'localhost') -and $databasePort -eq 3306) {
            Write-Host 'Starting local MySQL84 service...'
            Start-Service -Name MySQL84 -ErrorAction Stop
        } elseif ($databaseHost -in @('127.0.0.1', 'localhost') -and $databasePort -eq 3307 -and
                  (Test-Path -LiteralPath $portableServer) -and (Test-Path -LiteralPath $portableConfig)) {
            Write-Host 'Starting existing portable MariaDB...'
            Start-Process -FilePath $portableServer -ArgumentList ('--defaults-file="' + $portableConfig + '"') -WindowStyle Hidden | Out-Null
        } else {
            throw "Start the configured database at ${databaseHost}:$databasePort."
        }
        $databaseReady = $false
        for ($attempt = 0; $attempt -lt 60; $attempt++) {
            if (Test-MvpDatabasePort) { $databaseReady = $true; break }
            Start-Sleep -Milliseconds 500
        }
        if (-not $databaseReady) { throw 'Database did not become available within 30 seconds.' }
    }
    $null = Require-Setting 'MVP_DB_USER'
    Request-PrivateSetting 'MVP_DB_PASSWORD' 'MySQL application account password'
    $null = Require-Setting 'MVP_DB_PASSWORD'
    if ($PrepareDemo) {
        if ($SkipBuild) { throw 'PrepareDemo requires a build; omit -SkipBuild.' }
        if ($mode -ne 'fake') { throw 'PrepareDemo is for local fake provider mode.' }
        Request-PrivateSetting 'MVP_DEMO_PASSWORD' 'Choose an app login password for new demo accounts'
        Set-MvpEnvironment 'MVP_DEMO_SEED_ENABLED' 'true'
    }
    $origin = Require-Setting 'MVP_BACKEND_URL'
    $uri = $null
    if (-not [Uri]::TryCreate($origin, [UriKind]::Absolute, [ref]$uri) -or $uri.Scheme -ne 'http' -or
        $uri.Host -ne '127.0.0.1' -or $uri.AbsolutePath -ne '/' -or $uri.Query -or $uri.Fragment -or $uri.UserInfo) {
        throw 'MVP_BACKEND_URL must be an http://127.0.0.1:PORT origin.'
    }
    if ((Require-Setting 'MVP_TRACKING_BASE_URL').TrimEnd('/') -ne $origin.TrimEnd('/')) {
        throw 'MVP_TRACKING_BASE_URL must match MVP_BACKEND_URL for this localhost demonstration.'
    }
    $profiles = 'mvp,fake-providers'
    Set-MvpEnvironment 'SPRING_PROFILES_INCLUDE' ''
    if ($mode -eq 'real') {
        foreach ($key in @('GMAIL_CLIENT_ID','GMAIL_CLIENT_SECRET','GMAIL_SENDER_REFRESH_TOKEN','GMAIL_REPORT_REFRESH_TOKEN')) {
            # Explicit credential values take precedence over fallback OAuth file paths.
            $credentialValue = [Environment]::GetEnvironmentVariable($key, 'Process')
            if ($PreferEnvironment -and -not [string]::IsNullOrWhiteSpace($credentialValue)) {
                $null = Require-Setting $key
                continue
            }
            # OAuth files contain one secret value each; paths are relative to the repository root.
            $secretPath = [Environment]::GetEnvironmentVariable(($key + '_FILE'), 'Process')
            if ([string]::IsNullOrWhiteSpace($secretPath)) {
                $null = Require-Setting $key
                continue
            }
            $secretPath = Require-Setting ($key + '_FILE')
            if (-not (Test-Path -LiteralPath $secretPath -PathType Leaf)) { throw "Missing OAuth file for $key." }
            Set-MvpEnvironment $key ([IO.File]::ReadAllText((Resolve-Path -LiteralPath $secretPath).Path).Trim())
            $null = Require-Setting $key
        }
        Request-PrivateSetting 'GEMINI_API_KEY' 'Gemini API key'
        if ([string]::IsNullOrWhiteSpace($env:GEMINI_MODEL)) {
            Set-MvpEnvironment 'GEMINI_MODEL' ((Read-Host 'Gemini model ID available in your account').Trim())
        }
        foreach ($key in @('GMAIL_SENDER','GMAIL_REPORTER','GEMINI_MODEL','GEMINI_API_KEY')) { $null = Require-Setting $key }
        if ($env:GMAIL_SENDER -eq $env:GMAIL_REPORTER) { throw 'Use distinct sending and reporting mailboxes.' }
        $profiles = 'mvp,gmail-outbound,gmail-inbound,gemini'
    }
    if ($PSBoundParameters.ContainsKey('DemoAiFaultResultId')) {
        if ($mode -ne 'real') { throw 'The demo AI fault requires real provider mode.' }
        $profiles += ',demo-ai-fault'
        Set-MvpEnvironment 'MVP_DEMO_AI_FAULT_RESULT_ID' ([string]$DemoAiFaultResultId)
    }
    # Reject reuse before building. Binding the real listener is the final race-safe port check.
    $probe = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, $uri.Port)
    $probe.Server.ExclusiveAddressUse = $true
    try { $probe.Start() } catch { throw "Backend port $($uri.Port) is busy. Reuse is unsupported; stop the other service or configure another port." }
    finally { $probe.Stop() }
    $logDirectory = Join-Path $PSScriptRoot ('.mvp-local/logs/' + [DateTime]::UtcNow.ToString('yyyyMMdd-HHmmss-ffff'))
    $null = New-Item -ItemType Directory -Path $logDirectory -Force
    Write-Host "MVP provider mode: $mode. Logs: $logDirectory"
    if (-not $SkipBuild) {
        Write-Host 'Building the reactor and preparing the desktop runtime...'
        $buildGoal = if ($PrepareDemo -or $PrepareRecipient -or $CheckGemini) { 'install' } else { 'package' }
        $mavenExitCode = Invoke-MvpMaven @('-B', '-q', $repositoryOption, '-DskipTests', $buildGoal) 'build.log'
        if ($mavenExitCode -ne 0) { $exitCode = $mavenExitCode; throw 'Reactor build failed; see build.log.' }
        $mavenExitCode = Invoke-MvpMaven @('-B', '-q', $repositoryOption, '-pl', 'desktop', 'dependency:copy-dependencies', '-DincludeScope=runtime', '-DoutputDirectory=target/mvp-lib') 'desktop-runtime.log'
        if ($mavenExitCode -ne 0) { $exitCode = $mavenExitCode; throw 'Desktop runtime preparation failed; see desktop-runtime.log.' }
    }
    $backendJar = Join-Path $PSScriptRoot 'backend/target/backend-1.0-SNAPSHOT-app.jar'
    $desktopJar = Join-Path $PSScriptRoot 'desktop/target/desktop-1.0-SNAPSHOT.jar'
    $libraries = @(Get-ChildItem -LiteralPath 'desktop/target/mvp-lib' -Filter '*.jar' -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -match '^javafx-.*-win.jar$|^gson-' } | ForEach-Object FullName)
    if (-not (Test-Path $backendJar) -or -not (Test-Path $desktopJar) -or $libraries.Count -lt 5) {
        throw 'Packaged backend/desktop runtime missing. Run without -SkipBuild.'
    }
    if ($PrepareDemo) {
        foreach ($databaseAction in @('migrate', 'seed')) {
            Write-Host "Preparing demo database: $databaseAction..."
            $mavenExitCode = Invoke-MvpMaven @('-B', '-q', $repositoryOption, '-f', 'backend/pom.xml', '-Pmvp-db', 'compile', 'exec:java', "-Dexec.args=$databaseAction") "$databaseAction.log"
            if ($mavenExitCode -ne 0) { $exitCode = $mavenExitCode; throw "Demo database $databaseAction failed; see $databaseAction.log in $logDirectory." }
        }
        Write-Host 'Demo login: organization a, manager@a.example.invalid, using the demo password supplied at first setup.'
    }
    if ($PrepareRecipient) {
        Write-Host 'Preparing the controlled test recipient...'
        $mavenExitCode = Invoke-MvpMaven @('-B', '-q', $repositoryOption, '-f', 'backend/pom.xml', '-Pmvp-db', 'compile', 'exec:java', '-Dexec.args=prepare-recipient') 'prepare-recipient.log'
        if ($mavenExitCode -ne 0) { $exitCode = $mavenExitCode; throw "Recipient setup failed; see prepare-recipient.log in $logDirectory." }
    }
    if ($CheckGemini) {
        Write-Host 'Checking Gemini generation and independent review (no email)...'
        $mavenExitCode = Invoke-MvpMaven @('-B', '-q', $repositoryOption, '-f', 'backend/pom.xml', '-Pgemini-check', 'compile', 'exec:java') 'gemini-check.log'
        if ($mavenExitCode -ne 0) { $exitCode = $mavenExitCode; throw "Gemini check failed; see gemini-check.log in $logDirectory." }
        Write-Host 'Gemini generation and independent review passed.'
    }
    $backend = Start-MvpJava @('-jar', $backendJar, "--spring.profiles.active=$profiles", '--server.address=127.0.0.1', "--server.port=$($uri.Port)") 'backend'
    $deadline = [DateTime]::UtcNow.AddSeconds($ReadyTimeoutSeconds)
    $ready = $false
    while ([DateTime]::UtcNow -lt $deadline) {
        if ($backend.HasExited) { $exitCode = $backend.ExitCode; if ($exitCode -eq 0) { $exitCode = 1 }; throw 'Backend exited before readiness. Check backend logs for database, migration or provider configuration errors.' }
        try {
            $response = Invoke-RestMethod -Uri ($origin.TrimEnd('/') + '/ready') -TimeoutSec 2
            if ($response.status -eq 'UP' -and $response.pid -eq [string]$backend.Id) { $ready = $true; break }
        } catch { } # Startup connection failures are expected until the bounded deadline.
        Start-Sleep -Milliseconds 250
    }
    if ($backend.HasExited) {
        $exitCode = $backend.ExitCode
        if ($exitCode -eq 0) { $exitCode = 1 }
        throw 'Backend exited before readiness. Check backend logs for database, migration or provider configuration errors.'
    }
    if (-not $ready) { throw "Backend readiness timed out after $ReadyTimeoutSeconds seconds. Check backend logs for database/migration errors." }
    Write-Host 'Backend database is ready. Opening JavaFX login; close the client to stop this backend.'
    $modulePath = (@($desktopJar) + $libraries) -join ';'
    $client = Start-MvpJava @('--module-path', $modulePath, '-m', 'phishing_simulation.com.phishing_simulation_system.desktop/phishing_simulation.com.phishing_simulation_system.App') 'desktop'
    while (-not $client.WaitForExit(250)) {
        if ($backend.HasExited) { throw 'Backend stopped while the desktop was open. See backend logs.' }
    }
    $exitCode = $client.ExitCode
    if ($exitCode -ne 0) { throw "Desktop exited with code $exitCode. See desktop logs." }
} catch {
    [Console]::Error.WriteLine("MVP startup: $($_.Exception.Message)")
} finally {
    for ($index = $ownedProcesses.Count - 1; $index -ge 0; $index--) {
        try { Stop-OwnedProcess $ownedProcesses[$index] }
        catch { $exitCode = 1; [Console]::Error.WriteLine("MVP cleanup: $($_.Exception.Message)") }
    }
    foreach ($copy in $logCopies) {
        try { $null = $copy.Task.Wait(5000) }
        catch { $exitCode = 1; [Console]::Error.WriteLine('MVP cleanup: failed to finish writing a process log.') }
        finally { $copy.Stream.Dispose() }
    }
    foreach ($process in $ownedProcesses) { $process.Dispose() }
    foreach ($key in $savedEnvironment.Keys) { [Environment]::SetEnvironmentVariable($key, $savedEnvironment[$key], 'Process') }
    Pop-Location
}
exit $exitCode
