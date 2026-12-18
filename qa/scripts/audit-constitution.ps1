# Auditoría determinista de cumplimiento de constitution.md y reglas estáticas locales (JaranaBar BAR-v4).
$ErrorActionPreference = 'Stop'

$beMain = 'backend/src/main/java'
$feApp = 'frontend/src/app'

Write-Output '=== 1. BLOQUES CATCH VACIOS (Java y TS) ==='
$javaFiles = Get-ChildItem -Path $beMain -Recurse -Filter '*.java'
$emptyJavaCatch = @()
foreach ($f in $javaFiles) {
    $raw = Get-Content -LiteralPath $f.FullName -Raw
    if ($raw -match 'catch\s*\([^)]+\)\s*\{\s*\}') {
        $emptyJavaCatch += $f.FullName
    }
}
Write-Output "Java catch vacios: $($emptyJavaCatch.Count)"
$emptyJavaCatch | ForEach-Object { Write-Output "  - $_" }

$tsFiles = Get-ChildItem -Path $feApp -Recurse -Filter '*.ts' | Where-Object { $_.Name -notlike '*.spec.ts' }
$emptyTsCatch = @()
foreach ($f in $tsFiles) {
    $raw = Get-Content -LiteralPath $f.FullName -Raw
    if ($raw -match 'catch\s*(\([^)]*\))?\s*\{\s*\}') {
        $emptyTsCatch += $f.FullName
    }
}
Write-Output "TS catch vacios: $($emptyTsCatch.Count)"
$emptyTsCatch | ForEach-Object { Write-Output "  - $_" }

Write-Output '=== 2. SYSTEM.OUT / PRINTSTACKTRACE EN BACKEND ==='
$sysOut = Select-String -Path "$beMain\**\*.java" -Pattern 'System\.out\.print|System\.err\.print|\.printStackTrace\(' -ErrorAction SilentlyContinue
Write-Output "Ocurrencias System.out/printStackTrace: $($sysOut.Count)"
$sysOut | ForEach-Object { Write-Output "  - $($_.Path):$($_.LineNumber): $($_.Line.Trim())" }

Write-Output '=== 3. APIS DOM INSEGURAS EN FRONTEND ==='
$domUnsafe = Select-String -Path "$feApp\**\*.ts","$feApp\**\*.html" -Pattern 'innerHTML|outerHTML|bypassSecurityTrust|document\.write|\beval\(|new Function' -ErrorAction SilentlyContinue
Write-Output "Ocurrencias DOM inseguras: $($domUnsafe.Count)"
$domUnsafe | ForEach-Object { Write-Output "  - $($_.Path):$($_.LineNumber): $($_.Line.Trim())" }

Write-Output '=== 4. URLS /api/v1 HARDCODEADAS EN FRONTEND (fuera de environments) ==='
$hardcodedApi = Select-String -Path "$feApp\**\*.ts" -Pattern "['""`]/api/v1" -ErrorAction SilentlyContinue | Where-Object { $_.Path -notlike '*.spec.ts' }
Write-Output "Ocurrencias /api/v1 hardcodeado: $($hardcodedApi.Count)"
$hardcodedApi | ForEach-Object { Write-Output "  - $($_.Path):$($_.LineNumber): $($_.Line.Trim())" }

Write-Output '=== 5. DOUBLE / FLOAT EN MODELOS Y DTOS BACKEND ==='
$doubleFields = Select-String -Path "$beMain\com\percy\cursos\model\*.java","$beMain\com\percy\cursos\dto\*.java" -Pattern '\b(double|Double|float|Float)\b' -ErrorAction SilentlyContinue
Write-Output "Campos Double/Float en model/dto: $($doubleFields.Count)"
$doubleFields | ForEach-Object { Write-Output "  - $($_.Path):$($_.LineNumber): $($_.Line.Trim())" }

Write-Output '=== 6. APIS CRIPTOGRAFICAS DEPRECADAS ==='
$cryptoDep = Select-String -Path "$beMain\**\*.java" -Pattern 'SignatureAlgorithm\.|MessageDigest\.getInstance\("MD5"\)|MessageDigest\.getInstance\("SHA-1"\)' -ErrorAction SilentlyContinue
Write-Output "Ocurrencias cripto deprecadas: $($cryptoDep.Count)"
$cryptoDep | ForEach-Object { Write-Output "  - $($_.Path):$($_.LineNumber): $($_.Line.Trim())" }
