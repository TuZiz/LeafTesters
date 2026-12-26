$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot
$out=Join-Path $root "build/test-$([guid]::NewGuid().ToString('N'))"
New-Item -ItemType Directory $out | Out-Null
Push-Location $out
try {
 $examples=(Get-ChildItem "$root/examples/*" -Include *.txt,*.yaml,*.yml).FullName
 'steps: [select 9]' | Set-Content bad.yml -Encoding utf8
 foreach($client in 'Java','Bedrock'){
  $jar="$root/dist/$($client)Tester.jar"
  $flow="$($client)Flow"
  java -jar $jar lint @examples
  if($LASTEXITCODE){throw 'lint failed'}
  java -jar $jar lint bad.yml 2>bad.log
  if(!$LASTEXITCODE){throw 'accepted invalid hotbar index'}
  javac -proc:none -encoding UTF-8 -cp $jar -d . "$PSScriptRoot/$flow.java" "$PSScriptRoot/WorldChecks.java"
  if($LASTEXITCODE){throw 'test compilation failed'}
  java -cp ".;$jar" WorldChecks $flow
  if($LASTEXITCODE){throw 'world guards failed'}
  foreach($file in "$root/examples/orders.txt","$root/examples/item-flow.yml","$PSScriptRoot/transfer.txt","$PSScriptRoot/world.yml"){
   java -cp ".;$jar" $flow connect mock 1 $file
   if($LASTEXITCODE){throw "mock flow failed $client $file"}
  }
  if($client -eq 'Bedrock'){
   java -Dreject=true -cp ".;$jar" $flow connect mock 1 "$PSScriptRoot/transfer.txt" 2>reject.log
   if(!$LASTEXITCODE -or !(Select-String 'STACK ERROR' BedrockFlow-*.json)){throw 'rejection not caught'}
  }
 }
 'PASS mock flows'
}finally{Pop-Location}
