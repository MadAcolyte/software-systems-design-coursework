# Windows lifecycle tests. Run after package and desktop dependency:copy-dependencies.
$ErrorActionPreference = 'Stop'
$root = Split-Path (Split-Path $PSScriptRoot)
$fixture = Join-Path $root ('target/task27 fixture with spaces ' + [Guid]::NewGuid().ToString('N'))
$null = New-Item -ItemType Directory -Path "$fixture/backend/target", "$fixture/desktop/target/mvp-lib", "$fixture/source", "$fixture/classes", "$fixture/client-classes" -Force
Copy-Item "$root/run-mvp.ps1" $fixture
Copy-Item "$root/desktop/target/mvp-lib/*.jar" "$fixture/desktop/target/mvp-lib"
@'
import java.net.*;
import java.nio.charset.StandardCharsets;
public class Backend {
  public static void main(String[] args) throws Exception {
    System.out.println(ProcessHandle.current().pid());
    String mode = System.getenv("MVP_TEST_SCENARIO");
    if (mode.equals("backend-failure")) System.exit(23);
    int port = 0;
    for (String arg : args) if (arg.startsWith("--server.port=")) port = Integer.parseInt(arg.substring(14));
    try (ServerSocket server = new ServerSocket(port, 10, InetAddress.getByName("127.0.0.1"))) {
      while (true) try (Socket socket = server.accept()) {
        var reader = new java.io.BufferedReader(new java.io.InputStreamReader(socket.getInputStream()));
        String line;
        while ((line = reader.readLine()) != null && !line.isEmpty()) { }
        String pid = mode.equals("timeout") ? "0" : Long.toString(ProcessHandle.current().pid());
        byte[] body = ("{\"status\":\"UP\",\"pid\":\""+pid+"\"}").getBytes(StandardCharsets.UTF_8);
        socket.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: "+body.length+"\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        socket.getOutputStream().write(body);
      }
    }
  }
}
'@ | Set-Content "$fixture/source/Backend.java"
@'
module phishing_simulation.com.phishing_simulation_system.desktop { }
'@ | Set-Content "$fixture/source/module-info.java"
@'
package phishing_simulation.com.phishing_simulation_system;
public class App {
  public static void main(String[] args) throws Exception {
    java.nio.file.Files.writeString(java.nio.file.Path.of("client-opened"), "opened after readiness");
    Thread.sleep(300);
    if (System.getenv("MVP_TEST_SCENARIO").equals("client-crash")) System.exit(17);
  }
}
'@ | Set-Content "$fixture/source/App.java"
& javac -d "$fixture/classes" "$fixture/source/Backend.java"
if ($LASTEXITCODE) { throw 'Fixture compilation failed.' }
& jar --create --file "$fixture/backend/target/backend-1.0-SNAPSHOT-app.jar" --main-class Backend -C "$fixture/classes" .
& javac -d "$fixture/client-classes" "$fixture/source/module-info.java" "$fixture/source/App.java"
if ($LASTEXITCODE) { throw 'Client fixture compilation failed.' }
& jar --create --file "$fixture/desktop/target/desktop-1.0-SNAPSHOT.jar" -C "$fixture/client-classes" .

function Assert-Scenario([string]$Scenario, [int]$Expected, [bool]$ClientExpected, [switch]$Build, [switch]$EnvironmentOnly, [switch]$EnvironmentOverrides) {
    $listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, 0)
    $listener.Start(); $port = $listener.LocalEndpoint.Port; $listener.Stop()
    @"
@{
 MVP_PROVIDER_MODE='fake'
 MVP_DB_URL='jdbc:mariadb://127.0.0.1:1/phishing_mvp'
 MVP_DB_USER='fixture'
 MVP_DB_PASSWORD='fixture-only'
 MVP_BACKEND_URL='http://127.0.0.1:$port'
 MVP_TRACKING_BASE_URL='http://127.0.0.1:$port'
 MVP_TEST_SCENARIO='$Scenario'
}
"@ | Set-Content "$fixture/test.psd1"
    if (Test-Path "$fixture/client-opened") { Remove-Item -LiteralPath "$fixture/client-opened" }
    $busyListener = $null
    $inheritedEnvironment = @{}
    if ($Scenario -eq 'busy') {
        $busyListener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, $port)
        $busyListener.Start()
    }
    try {
        $options = @('-NoProfile','-ExecutionPolicy','Bypass','-File', "$fixture/run-mvp.ps1", '-Config','test.psd1','-ReadyTimeoutSeconds','2')
        if ($Scenario -eq 'missing-config') { $options[6] = 'absent.psd1' }
        if ($Scenario -eq 'missing-setting') {
            (Get-Content "$fixture/test.psd1" -Raw).Replace("MVP_DB_USER='fixture'", "MVP_DB_USER='<required>'") | Set-Content "$fixture/test.psd1"
        }
        if ($Scenario -eq 'legacy-database') {
            (Get-Content "$fixture/test.psd1" -Raw).Replace('/phishing_mvp', '/legacy_database') | Set-Content "$fixture/test.psd1"
        }
        if ($EnvironmentOnly -or $EnvironmentOverrides) {
            $environmentSettings = Import-PowerShellDataFile -LiteralPath "$fixture/test.psd1"
            $options += '-PreferEnvironment'
            if ($EnvironmentOnly) { $options[6] = 'absent.psd1' }
            if ($EnvironmentOverrides) {
                # The dummy backend never calls Gmail; these values only exercise launcher validation.
                $environmentSettings['MVP_PROVIDER_MODE'] = 'real'
                $environmentSettings['GMAIL_SENDER'] = 'sender@example.invalid'
                $environmentSettings['GMAIL_REPORTER'] = 'reporter@example.invalid'
                $environmentSettings['GEMINI_MODEL'] = 'fixture-model'
                $environmentSettings['GEMINI_API_KEY'] = 'fixture-key'
                foreach ($key in @('GMAIL_CLIENT_ID','GMAIL_CLIENT_SECRET','GMAIL_SENDER_REFRESH_TOKEN','GMAIL_REPORT_REFRESH_TOKEN')) {
                    $environmentSettings[$key] = 'fixture-credential'
                }
                $fileSettings = [IO.File]::ReadAllText("$fixture/test.psd1")
                $fileSettings = $fileSettings.Replace("MVP_TEST_SCENARIO='$Scenario'", "MVP_TEST_SCENARIO='backend-failure'")
                $fileSettings = $fileSettings.Replace('}', " GMAIL_CLIENT_ID_FILE='missing-oauth-file.txt'`n}")
                [IO.File]::WriteAllText("$fixture/test.psd1", $fileSettings)
            }
            foreach ($key in $environmentSettings.Keys) {
                $inheritedEnvironment[$key] = [Environment]::GetEnvironmentVariable($key, 'Process')
                [Environment]::SetEnvironmentVariable($key, [string]$environmentSettings[$key], 'Process')
            }
        }
        $savedJdk = $env:JAVA_HOME
        if ($Scenario -eq 'missing-jdk') { $env:JAVA_HOME = "$fixture/nonexistent-jdk" }
        if (-not $Build) { $options += '-SkipBuild' }
        $previousPreference = $ErrorActionPreference
        $ErrorActionPreference = 'Continue'
        $output = & powershell @options 2>&1
        $actual = $LASTEXITCODE
        $env:JAVA_HOME = $savedJdk
        $ErrorActionPreference = $previousPreference
        if ($actual -ne $Expected) { throw "$Scenario returned $actual, expected $Expected. $output" }
        if ((Test-Path "$fixture/client-opened") -ne $ClientExpected) { throw "${Scenario}: incorrect client readiness ordering." }
        $logs = Get-ChildItem "$fixture/.mvp-local/logs" -Directory -ErrorAction SilentlyContinue | Sort-Object Name -Descending | Select-Object -First 1
        if ($logs -and (Test-Path "$($logs.FullName)/backend.log") -and $Scenario -ne 'busy') {
            $backendId = Get-Content "$($logs.FullName)/backend.log" -TotalCount 1
            if ($backendId -match '^\d+$' -and (Get-Process -Id ([int]$backendId) -ErrorAction SilentlyContinue)) { throw "Owned backend $backendId survived $Scenario." }
        }
        if ($busyListener -and -not $busyListener.Server.IsBound) { throw 'Unrelated listener was stopped.' }
        Write-Host "PASS $Scenario (exit $actual)"
    } finally {
        if ($busyListener) { $busyListener.Stop() }
        foreach ($key in $inheritedEnvironment.Keys) {
            [Environment]::SetEnvironmentVariable($key, $inheritedEnvironment[$key], 'Process')
        }
    }
}
Assert-Scenario 'success' 0 $true
Assert-Scenario 'environment-only' 0 $true -EnvironmentOnly
Assert-Scenario 'environment-overrides' 0 $true -EnvironmentOverrides
Assert-Scenario 'client-crash' 17 $true
Assert-Scenario 'backend-failure' 23 $false
Assert-Scenario 'timeout' 1 $false
Assert-Scenario 'busy' 1 $false
Assert-Scenario 'missing-config' 1 $false
Assert-Scenario 'missing-setting' 1 $false
Assert-Scenario 'missing-jdk' 1 $false
Assert-Scenario 'legacy-database' 1 $false
'@exit /b 37' | Set-Content "$fixture/mvnw.cmd"
Assert-Scenario 'build-failure' 37 $false -Build
Write-Host "Lifecycle fixture retained for inspection: $fixture"
