# Ejecutar una sola vez en el equipo del local. Las actualizaciones normales usan docker compose up.
[CmdletBinding()]
param([switch]$ConfirmarApertura)
$ErrorActionPreference = 'Stop'
if (-not $ConfirmarApertura) { throw 'La apertura borra operaciones y sustituye carta y mesas. Requiere -ConfirmarApertura.' }

function Invoke-BarCompose {
    & docker compose @args
    if ($LASTEXITCODE -ne 0) { throw "Docker Compose fallo en $($args[0]) (codigo $LASTEXITCODE)." }
}

Push-Location (Split-Path -Parent $PSScriptRoot)
try {
    Invoke-BarCompose config --quiet
    Invoke-BarCompose up -d --wait bar-database
    $stamp = Get-Date -Format 'yyyyMMdd-HHmmss-fff'
    $dir = Join-Path $HOME 'TAITA-respaldos'
    New-Item -ItemType Directory -Path $dir -Force | Out-Null
    $backup = Join-Path $dir "pre-apertura-$stamp.dump"
    $tmp = "/tmp/taita-$stamp"
    $db = @('exec','-T','bar-database','sh','-ec')
    $userName = Invoke-BarCompose exec -T bar-database printenv POSTGRES_USER
    $database = Invoke-BarCompose exec -T bar-database printenv POSTGRES_DB
    $applied = Invoke-BarCompose exec -T bar-database psql -X -U $userName -d $database -Atc "SELECT to_regclass('public.taita_apertura_v1') IS NOT NULL"
    if ($applied -ne 'f') { throw 'Apertura ya aplicada o estado desconocido. No se borraron datos.' }
    Invoke-BarCompose build bar-backend bar-frontend
    Invoke-BarCompose stop bar-frontend bar-backend
    try {
        Invoke-BarCompose @db ('umask 077; pg_dump -Fc -U $POSTGRES_USER -d $POSTGRES_DB -f ' + $tmp + '.dump; pg_restore -f /dev/null ' + $tmp + '.dump')
        Invoke-BarCompose cp "bar-database:$tmp.dump" $backup
        $digest = Invoke-BarCompose @db "sha256sum $tmp.dump"
        if ((Get-FileHash -Algorithm SHA256 -LiteralPath $backup).Hash -ne ($digest -split '\s+')[0]) {
            throw 'No coincide la copia de seguridad. Se cancela la apertura.'
        }
        Write-Host "Respaldo PostgreSQL verificado: $backup"
        # El arranque de Spring aplica el esquema de Hibernate, incluyendo receta_insumos.
        Invoke-BarCompose up -d --wait bar-backend
        Invoke-BarCompose stop bar-backend
        Invoke-BarCompose cp ./scripts/apertura.sql "bar-database:$tmp.sql"
        Invoke-BarCompose @db ('PGCLIENTENCODING=UTF8 psql -X -v ON_ERROR_STOP=1 -U $POSTGRES_USER -d $POSTGRES_DB -f ' + $tmp + '.sql')
    } finally {
        try {
            Invoke-BarCompose @db "rm -f $tmp.sql $tmp.dump"
        } finally {
            Invoke-BarCompose up -d --wait
            Invoke-BarCompose ps
        }
    }
    Write-Host 'Apertura aplicada. Imprime los nuevos QR de mesa antes de atender.'
} finally {
    Pop-Location
}
