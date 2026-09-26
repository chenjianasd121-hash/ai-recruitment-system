$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

try {
  $java = if ($env:JAVA_HOME) {
    Join-Path $env:JAVA_HOME "bin\java.exe"
  } else {
    (Get-Command java -ErrorAction Stop).Source
  }
  $jar = Join-Path $PSScriptRoot "target\ai-match-backend-0.1.0.jar"
  & $java -jar $jar --spring.profiles.active=dm *> "backend-current.log"
} catch {
  $_ | Out-String | Set-Content -Encoding UTF8 -LiteralPath "backend-current.err"
  throw
}
