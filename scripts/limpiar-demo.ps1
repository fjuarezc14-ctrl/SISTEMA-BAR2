# Reinicia solo los registros operativos/pagos en desarrollo sin tocar configuraciones, usuarios, mesas ni carta.
# Uso: .\scripts\limpiar-demo.ps1  (o .\scripts\limpiar-demo.ps1 -Force para ejecutar sin preguntar)
[CmdletBinding()]
param([switch]$Force)
$ErrorActionPreference = 'Stop'

if (-not $Force) {
    $resp = Read-Host 'Esto borrara pagos, ventas, pedidos, turnos, reservas y tickets locales (sin tocar configuraciones ni catalogo). Continuar? [s/N]'
    if ($resp -notin @('s', 'S', 'si', 'SI', 'y', 'Y')) {
        Write-Host 'Operacion cancelada.'
        exit 0
    }
}

Push-Location (Split-Path -Parent $PSScriptRoot)
try {
    & docker compose exec -T bar-database sh -c 'psql -X -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "BEGIN; TRUNCATE anulaciones, cash_audit_events, detalle_pedidos, detalle_ventas, issued_tickets, pagos, pedidos, qr_order_payments, reservation_guests, reservation_tables, reservations, table_sessions, turnos_caja, ventas, waiter_handovers, waiter_shifts RESTART IDENTITY; UPDATE mesas SET estado = '\''LIBRE'\''; COMMIT;"'
    if ($LASTEXITCODE -ne 0) {
        throw "Error al limpiar la base de datos (codigo $LASTEXITCODE)."
    }
    Write-Host 'Registros operativos limpiados. Configuraciones, usuarios, mesas y catalogo intactos.'
} finally {
    Pop-Location
}
