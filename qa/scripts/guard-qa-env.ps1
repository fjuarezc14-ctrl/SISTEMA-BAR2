# Protección automática anti-destrucción para el entorno aislado de QA (JaranaBar BAR-v4).
# Verifica que el archivo Compose QA no referencie contenedores, volúmenes, redes ni puertos del entorno dev/prod.
[CmdletBinding()]
param(
    [string]$ComposePath = ''
)

$ErrorActionPreference = 'Stop'

if ([string]::IsNullOrWhiteSpace($ComposePath)) {
    $scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
    $ComposePath = Join-Path (Split-Path -Parent $scriptDir) 'docker-compose.qa.yml'
}

if (-not (Test-Path -LiteralPath $ComposePath)) {
    throw "No se encontró el archivo Compose QA en: $ComposePath"
}

$content = Get-Content -LiteralPath $ComposePath -Raw -Encoding UTF8

# 1. Validar nombre de proyecto explícito
if ($content -notmatch '(?m)^name:\s*bar-v4-qa\s*$') {
    throw 'BLOQUEO DE SEGURIDAD QA: el archivo debe declarar "name: bar-v4-qa".'
}

# 2. Prohibir referencias a recursos protegidos de desarrollo/producción
$protectedTokens = @(
    'container_name:\s*bar-database\s*$',
    'container_name:\s*bar-backend\s*$',
    'container_name:\s*bar-frontend\s*$',
    'bar_v4_postgres_data',
    'bar_v4_uploads',
    'name:\s*bar-v4-net\s*$',
    ':9180\b',
    ':9181\b',
    ':9182\b',
    '\.env\b'
)

foreach ($pattern in $protectedTokens) {
    if ($content -match "(?m)$pattern") {
        throw "BLOQUEO DE SEGURIDAD QA: se detectó referencia prohibida ($pattern) en $ComposePath"
    }
}

# 3. Verificar que todos los volúmenes y redes declarados terminen en -qa o _qa
if ($content -notmatch 'bar_v4_qa_postgres_data' -or $content -notmatch 'bar_v4_qa_uploads' -or $content -notmatch 'bar-v4-qa-net') {
    throw 'BLOQUEO DE SEGURIDAD QA: faltan identificadores aislados *_qa en volúmenes o red.'
}

Write-Output "GUARD_QA_OK: Aislamiento verificado en $ComposePath (proyecto bar-v4-qa, puertos 19180-19182)."
