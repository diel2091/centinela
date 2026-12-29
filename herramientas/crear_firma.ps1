# Crea la firma fija de la APK. No necesita Java. Se ejecuta UNA sola vez.
$ErrorActionPreference = 'Stop'
$dir = Join-Path ([Environment]::GetFolderPath('MyDocuments')) 'Firma Centinela'
$pfx = Join-Path $dir 'centinela.p12'
if (Test-Path $pfx) { Write-Host "Ya existe una firma en $dir. No se crea otra: las PDT no podrian actualizar." -ForegroundColor Yellow; return }
New-Item -ItemType Directory -Force $dir | Out-Null
$b = New-Object byte[] 24
[Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b)
$clave = [Convert]::ToBase64String($b) -replace '[^A-Za-z0-9]', 'x'
$c = New-SelfSignedCertificate -Type Custom -Subject 'CN=Centinela, O=ASW' -FriendlyName 'centinela' -KeyAlgorithm RSA -KeyLength 2048 -HashAlgorithm SHA256 -KeyExportPolicy Exportable -KeyUsage DigitalSignature -NotAfter (Get-Date).AddYears(30) -CertStoreLocation Cert:\CurrentUser\My
Export-PfxCertificate -Cert $c -FilePath $pfx -Password (ConvertTo-SecureString $clave -AsPlainText -Force) | Out-Null
Remove-Item "Cert:\CurrentUser\My\$($c.Thumbprint)" -DeleteKey
[IO.File]::WriteAllText((Join-Path $dir 'KEYSTORE_BASE64.txt'), [Convert]::ToBase64String([IO.File]::ReadAllBytes($pfx)))
[IO.File]::WriteAllText((Join-Path $dir 'KEYSTORE_PASSWORD.txt'), $clave)
Write-Host "Listo. Guarda copia de esta carpeta en un lugar seguro y no la subas a GitHub:" -ForegroundColor Green
Write-Host $dir
Invoke-Item $dir
