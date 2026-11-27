# Publie une nouvelle version du plugin XSMP.
#   .\scripts\release.ps1 1.0.1
# -> met à jour gradle.properties, commit, crée le tag v1.0.1 et pousse.
# GitHub Actions compile alors le plugin et publie XSMP.jar dans une release.
# Sur le serveur : /xsmp reload (télécharge) puis /xsmp restart 1m (installe).
param(
    [Parameter(Mandatory = $true)]
    [string]$Version
)

$ErrorActionPreference = "Stop"
Set-Location (Join-Path $PSScriptRoot "..")

if ($Version -notmatch '^\d+\.\d+\.\d+$') {
    Write-Error "Version invalide '$Version' (format attendu : 1.2.3)"
}
if (git tag --list "v$Version") {
    Write-Error "Le tag v$Version existe déjà."
}
if (git status --porcelain) {
    Write-Error "Il reste des modifications non commitées : commite-les d'abord."
}

& .\gradlew.bat build -PpluginVersion=$Version --no-daemon -q
if ($LASTEXITCODE -ne 0) { Write-Error "Le build a échoué." }

# Pack de ressources : publié sur le repo PUBLIC Slipers/XSMP-pack sous packs/<sha1>.zip
# (les joueurs le téléchargent de là ; la release GitHub Actions vérifie qu'il y est bien).
$packRepo = "Slipers/XSMP-pack"
$zip = Join-Path (Get-Location) "build\pack\xsmp-pack.zip"
$sha = (Get-FileHash $zip -Algorithm SHA1).Hash.ToLowerInvariant()
$packPath = "packs/$sha.zip"
# (Windows PowerShell transforme la sortie d'erreur d'un exe en exception avec "Stop" : on assouplit le temps du test)
$ErrorActionPreference = "Continue"
gh api "repos/$packRepo/contents/$packPath" --silent 2>$null
$packExists = ($LASTEXITCODE -eq 0)
$ErrorActionPreference = "Stop"
if ($packExists) {
    Write-Host "Pack $($sha.Substring(0, 10)) déjà publié sur $packRepo."
} else {
    $body = @{
        message   = "Pack $($sha.Substring(0, 10)) (XSMP $Version)"
        content   = [Convert]::ToBase64String([System.IO.File]::ReadAllBytes($zip))
        committer = @{ name = "Slipers"; email = "76475106+Slipers@users.noreply.github.com" }
    } | ConvertTo-Json
    $bodyFile = Join-Path (Get-Location) "build\pack\upload.json"
    [System.IO.File]::WriteAllText($bodyFile, $body)
    gh api -X PUT "repos/$packRepo/contents/$packPath" --input $bodyFile --silent
    if ($LASTEXITCODE -ne 0) { Write-Error "Impossible de publier le pack sur $packRepo." }
    Write-Host "Pack $($sha.Substring(0, 10)) publié sur $packRepo."
}

$props = Get-Content gradle.properties
$props = $props -replace '^pluginVersion=.*$', "pluginVersion=$Version"
[System.IO.File]::WriteAllLines((Resolve-Path gradle.properties), $props)

git add gradle.properties
git commit -m "Version $Version"
git tag "v$Version"
git push
git push origin "v$Version"

Write-Host "v$Version poussée : la release sera prête dans 1 à 2 minutes (onglet Actions du repo)."
