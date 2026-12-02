param([string]$JavaHome = $env:JAVA_HOME)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
$sourceRoot = Join-Path $projectRoot 'android/app/src/main/java/com/tgwgroup/MiRearScreenSwitcher'
$output = Join-Path $projectRoot 'build/core-tests'
New-Item -ItemType Directory -Force $output | Out-Null
$exeSuffix = if ([Environment]::OSVersion.Platform -eq [PlatformID]::Win32NT) { '.exe' } else { '' }
$javac = if ($JavaHome) { Join-Path $JavaHome "bin/javac$exeSuffix" } else { 'javac' }
$java = if ($JavaHome) { Join-Path $JavaHome "bin/java$exeSuffix" } else { 'java' }
$sources = @('CommandRunner.java', 'TaskSnapshot.java', 'PhysicalDisplayId.java', 'RearAnimationManager.java', 'TaskServiceClient.java', 'LiquidMotion.java', 'LiquidSurface.java', 'RearChargeReadings.java', 'RearChargeSettings.java', 'RearChargeSession.java') | ForEach-Object { Join-Path $sourceRoot $_ }
$sources += Join-Path $sourceRoot 'TemperatureAlert.java'
$sources += Join-Path $sourceRoot 'RearChargeLaunchWindow.java'
$sources += Join-Path $sourceRoot 'RearChargeChart.java'
$sources += Join-Path $sourceRoot 'RearChargeCompactLayout.java'
$sources += Get-ChildItem (Join-Path $projectRoot 'tests/android-stubs') -Filter '*.java' -Recurse | ForEach-Object FullName
$sources += Get-ChildItem (Join-Path $projectRoot 'tests') -Filter '*Test.java' | ForEach-Object FullName
& $javac -encoding UTF-8 --release 11 -d $output $sources
if ($LASTEXITCODE -ne 0) { throw 'Core regression compilation failed' }
& $java -cp $output com.tgwgroup.MiRearScreenSwitcher.CoreRegressionTest
if ($LASTEXITCODE -ne 0) { throw 'Core regression tests failed' }

& $java -cp $output com.tgwgroup.MiRearScreenSwitcher.ConnectionRegressionTest
if ($LASTEXITCODE -ne 0) { throw 'Connection lifecycle tests failed' }

& $java -cp $output com.tgwgroup.MiRearScreenSwitcher.LiquidRegressionTest
if ($LASTEXITCODE -ne 0) { throw 'Liquid regression tests failed' }

& $java -cp $output com.tgwgroup.MiRearScreenSwitcher.RearChargeRegressionTest
if ($LASTEXITCODE -ne 0) { throw 'Rear charge regression tests failed' }

& $java -cp $output com.tgwgroup.MiRearScreenSwitcher.RearChargeSessionTest
if ($LASTEXITCODE -ne 0) { throw 'Charge session regression tests failed' }

& $java -cp $output com.tgwgroup.MiRearScreenSwitcher.RearChargeDeviceRegressionTest
if ($LASTEXITCODE -ne 0) { throw 'Device-report regression tests failed' }

& $java -cp $output com.tgwgroup.MiRearScreenSwitcher.TemperatureAlertTest
if ($LASTEXITCODE -ne 0) { throw 'Temperature-alert tests failed' }

& $java -cp $output com.tgwgroup.MiRearScreenSwitcher.RearChargeLaunchWindowTest
if ($LASTEXITCODE -ne 0) { throw 'Rear launch/recovery tests failed' }

& $java -cp $output com.tgwgroup.MiRearScreenSwitcher.RearChargeChartTest
if ($LASTEXITCODE -ne 0) { throw 'Adaptive chart tests failed' }

& $java -cp $output com.tgwgroup.MiRearScreenSwitcher.CompactLayoutTest
if ($LASTEXITCODE -ne 0) { throw 'Compact rear-panel layout tests failed' }
