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

$props = Get-Content gradle.properties
$props = $props -replace '^pluginVersion=.*$', "pluginVersion=$Version"
[System.IO.File]::WriteAllLines((Resolve-Path gradle.properties), $props)

git add gradle.properties
git commit -m "Version $Version"
git tag "v$Version"
git push
git push origin "v$Version"

Write-Host "v$Version poussée : la release sera prête dans 1 à 2 minutes (onglet Actions du repo)."
