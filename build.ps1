param([switch]$JavaOnly,[switch]$BedrockOnly)
$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$leaf=Join-Path $HOME 'Desktop/leaf'
$lib='dist/lib'
New-Item -ItemType Directory -Path $lib -Force|Out-Null
$geyser=@("$leaf/plugins/update/Geyser-Spigot.jar","$leaf/plugins/Geyser-Spigot.jar","$lib/Geyser-Spigot.jar") | Where-Object {(Test-Path $_) -and (Get-FileHash $_).Hash -eq 'BE88BD8C130B20482CE9F420219CC73123EFB6C5DAF46CE581A0DCE669B51973'} | Select-Object -First 1
if(!$geyser){throw 'Geyser 2.13.0 build missing'}
if(!$geyser.StartsWith($lib)){Copy-Item $geyser $lib -Force}
Get-ChildItem "$leaf/libraries" -Recurse -Filter *.jar | Where-Object Name -Match '^(netty-(buffer|codec|codec-base|codec-compression|codec-http|codec-http2|codec-dns|codec-socks|common|handler|handler-proxy|resolver|resolver-dns|transport|transport-native-unix-common)-4\.2\.17\.Final|gson-2.14.0|guava-33.6.0-jre|failureaccess-1.0.3|slf4j-api-2.0.18|commons-lang3-3.20.0|commons-codec-1.21.0|fastutil-8.5.19|annotations-26.1.0|jspecify-1.0.0|option-1.1.0|examination-(api|string)-1.3.0)\.jar$' | Copy-Item -Destination $lib -Force
foreach($main in 'JavaTester','BedrockTester'){
 if($JavaOnly -and $main -ne 'JavaTester'){continue}
 if($BedrockOnly -and $main -ne 'BedrockTester'){continue}
 $extra=@()
 if($main -eq 'BedrockTester'){
  Get-ChildItem "$leaf/libraries" -Recurse -Filter 'jna*-5.17.0.jar' | Where-Object Name -in 'jna-5.17.0.jar','jna-platform-5.17.0.jar' | Copy-Item -Destination $lib -Force
  $extra=@('src/BedrockCache.java')
 }
 $which=if($main -eq 'JavaTester'){'Java777.jar'}else{'Geyser-Spigot.jar'}
 if($main -eq 'JavaTester'){
  if(!(Test-Path "$lib/Java777.jar")){Copy-Item "$leaf/plugins/Geyser-Spigot.jar" "$lib/Java777.jar"}
  if((Get-FileHash "$lib/Java777.jar").Hash -ne '70E4653CD69C771DC456C20D7C909D3CE1542114981023C9E95EA3DC2EDD3648'){throw 'Java 777 codec mismatch'}
 }
 $libs=Get-ChildItem $lib -Filter *.jar|Where-Object {$_.Name -notin 'Geyser-Spigot.jar','Java777.jar' -or $_.Name -eq $which}|Sort-Object Name
 if($main -eq 'JavaTester'){$libs=$libs|Where-Object Name -NotLike 'jna*'}
 $cp=(($libs|ForEach-Object {"lib/"+$_.Name}) -join ' ')
 $out="build/$main-$([guid]::NewGuid().ToString('N'))"
 New-Item -ItemType Directory $out|Out-Null
 javac "-J-Duser.language=en" -proc:none -encoding UTF-8 --release 25 -cp ($libs.FullName -join ";") -d $out src/Tester.java src/World.java src/PlayerState.java src/Scenario.java "src/$main.java" @extra
 if($LASTEXITCODE){throw 'compile failed'}
 ("Manifest-Version: 1.0"+[Environment]::NewLine+"Main-Class: $main"+[Environment]::NewLine+"Class-Path: "+($cp -replace '(.{54})',('$1'+[Environment]::NewLine+' '))+[Environment]::NewLine) | Set-Content "$out.mf" -Encoding ascii
 if($main -eq 'JavaTester'){
  # Pinned Java777 registers each item in static initializer order.
  $ids=@(javap -cp "$lib/Java777.jar" -c org.geysermc.geyser.item.Items | ForEach-Object {
   if($_ -match 'putstatic .+// Field (\w+):Lorg/geysermc/geyser/item/'){ 'minecraft:'+$Matches[1].ToLowerInvariant() }
  })
  if($ids.Count -ne 1658 -or $ids[0] -ne 'minecraft:air' -or $ids[1] -ne 'minecraft:stone'){throw 'Java item index mismatch'}
  $ids | Set-Content "$out/items.txt" -Encoding ascii
 }
 jar cfm "$out.jar" "$out.mf" -C $out .
 if($LASTEXITCODE){throw 'jar failed'}
 Copy-Item "$out.jar" "dist/$main.jar" -Force
 java --enable-native-access=ALL-UNNAMED -jar "dist/$main.jar" selftest
 if($LASTEXITCODE){throw 'selftest failed'}
}
