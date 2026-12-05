# Publie le site de l'éditeur web (dossier web/) sur le dépôt public Slipers/XSMP-web (GitHub Pages).
# Utilisation : .\scripts\publish-web.ps1 ["message de commit"]
param([string]$Message = "Mise à jour de l'éditeur web")

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$src = Join-Path $root 'web'
$tmp = Join-Path ([IO.Path]::GetTempPath()) ('xsmp-web-' + [guid]::NewGuid().ToString('N'))

git clone --quiet https://github.com/Slipers/XSMP-web.git $tmp
if ($LASTEXITCODE -ne 0) { throw "Clonage de Slipers/XSMP-web impossible." }
try {
    Get-ChildItem $tmp -Force | Where-Object { $_.Name -ne '.git' } | Remove-Item -Recurse -Force
    Copy-Item (Join-Path $src '*') $tmp -Recurse -Force
    New-Item -ItemType File (Join-Path $tmp '.nojekyll') -Force | Out-Null

    Push-Location $tmp
    try {
        git config user.name 'Slipers'
        git config user.email '76475106+Slipers@users.noreply.github.com'
        git add -A
        if (-not (git status --porcelain)) {
            Write-Host 'Rien de nouveau à publier.'
            return
        }
        git commit --quiet -m $Message -m 'Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>'
        git push --quiet origin HEAD:main
        if ($LASTEXITCODE -ne 0) { throw 'Envoi impossible.' }
        Write-Host "Publié : https://slipers.github.io/XSMP-web/ (GitHub Pages met jusqu'à une minute à se mettre à jour)."
    } finally {
        Pop-Location
    }
} finally {
    Remove-Item $tmp -Recurse -Force -ErrorAction SilentlyContinue
}
