# Configura (o vuelve a subir) el portero de la IA de Surco en Cloudflare. Doble clic en F:\IA\Configurar portero.cmd
# 1) Crea la llave maestra si no existe (F:\IA\llaves, copia en D:\IA\llaves). NUNCA la reemplaza: los modelos ya
#    publicados dependen de ella.
# 2) wrangler login: se abre el navegador y TÚ autorizas el acceso a tu cuenta de Cloudflare (solo la primera vez).
# 3) Sube el portero, guarda su dirección en F:\IA\portero\url.txt y le pone la llave maestra como secreto.
$ErrorActionPreference = 'Continue'   # 'Stop' + avisos de wrangler en stderr cortaba el script en PowerShell 5.1
$Host.UI.RawUI.WindowTitle = 'Configurar portero de la IA'
$env:PATH = "F:\IA\herramientas\node;$env:PATH"
$env:npm_config_cache = 'F:\IA\cache\npm'
$env:WRANGLER_SEND_METRICS = 'false'
Set-Location F:\IA\portero
$maestra = 'F:\IA\llaves\surco-ia-maestra.txt'

if (-not (Test-Path $maestra)) {
    New-Item -ItemType Directory -Force F:\IA\llaves, D:\IA\llaves | Out-Null
    $b = New-Object byte[] 32
    [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b)
    [IO.File]::WriteAllText($maestra, [Convert]::ToBase64String($b))
    Copy-Item $maestra D:\IA\llaves\
    Write-Host 'Llave maestra creada en F:\IA\llaves (copia en D:\IA\llaves).' -ForegroundColor Yellow
    Write-Host 'Guarda otra copia fuera de esta PC (USB o gestor de contraseñas). No la subas a ningún lado.' -ForegroundColor Yellow
} else {
    Write-Host 'Llave maestra: ya existe (no se toca).' -ForegroundColor Cyan
}

Write-Host "`n== Sesión de Cloudflare" -ForegroundColor Cyan
# 10-dic: "wrangler whoami" con la salida capturada se quedaba esperando sin mostrar nada. Ahora: si no hay sesión
# guardada, "wrangler login" a la vista. Hay que DEJAR ESTA VENTANA ABIERTA hasta que diga que inició sesión.
$sesion = @("$env:USERPROFILE\.wrangler\config\default.toml", "$env:USERPROFILE\.config\.wrangler\config\default.toml",
            "$env:APPDATA\xdg.config\.wrangler\config\default.toml") | Where-Object { Test-Path $_ }
if (-not $sesion) {
    Write-Host 'Se abrirá el navegador: inicia sesión en Cloudflare y pulsa "Allow".' -ForegroundColor Yellow
    Write-Host 'NO cierres esta ventana: espera aquí hasta que diga "Successfully logged in".' -ForegroundColor Yellow
    npx wrangler login
    if ($LASTEXITCODE -ne 0) { Write-Host 'No se pudo iniciar sesión. Vuelve a intentarlo.' -ForegroundColor Red; Read-Host 'Enter para cerrar'; exit 1 }
} else {
    Write-Host 'Ya hay sesión guardada.'
}

Write-Host "`n== Subiendo el portero" -ForegroundColor Cyan
# Primero a la vista: con una cuenta nueva, wrangler pregunta el nombre del subdominio workers.dev (responde "y" y elige
# un nombre). Luego otra vez, capturada, solo para leer la dirección (ya no pregunta nada).
npx wrangler deploy
if ($LASTEXITCODE -ne 0) { Write-Host 'Falló la subida del portero.' -ForegroundColor Red; Read-Host 'Enter para cerrar'; exit 1 }
$salida = npx wrangler deploy 2>&1 | Out-String
$url = [regex]::Match($salida, 'https://[a-z0-9.-]+\.workers\.dev').Value
if (-not $url) { Write-Host 'No encontré la dirección del portero en la salida.' -ForegroundColor Red; Read-Host 'Enter para cerrar'; exit 1 }
[IO.File]::WriteAllText('F:\IA\portero\url.txt', $url)

Write-Host "`n== Guardando la llave maestra como secreto del portero" -ForegroundColor Cyan
(Get-Content $maestra -Raw).Trim() | npx wrangler secret put LLAVE_MAESTRA

# PowerShell 5.1 no usa TLS 1.2 por omisión; y un subdominio workers.dev recién creado tarda unos minutos en tener
# certificado (mientras tanto falla el "canal seguro"): se reintenta hasta 15 min.
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
$r = $null
for ($i = 0; $i -lt 30 -and -not $r; $i++) {
    try { $r = Invoke-RestMethod "$url/" } catch { Write-Host "  esperando a que el portero esté en línea... ($($i + 1)/30)"; Start-Sleep 30 }
}
if ($r.ok) { Write-Host "`nListo: el portero responde en $url" -ForegroundColor Green }
else { Write-Host "`nEl portero no respondió bien en $url" -ForegroundColor Red }
Read-Host 'Enter para cerrar'
