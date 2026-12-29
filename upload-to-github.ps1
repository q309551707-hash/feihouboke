# 一键把本项目（含图标、封面、APK）创建为 GitHub 公开仓库并推送
# 用法：.\upload-to-github.ps1 -Token "ghp_xxx"
# 需要 PAT 具备 repo 权限（github.com/settings/tokens）

param(
    [string]$Token = '',
    [string]$RepoName = 'sanjiaotie-podcast'
)

$ErrorActionPreference = 'Stop'
$env:HTTP_PROXY = ''; $env:HTTPS_PROXY = ''
$env:http_proxy = ''; $env:https_proxy = ''
$ProgressPreference = 'SilentlyContinue'
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

if (-not $Token) { $Token = Read-Host 'GitHub Personal Access Token (repo scope)' }
$headers = @{
    Authorization = "Bearer $Token"
    'User-Agent'  = 'SimplePodcast-Upload'
    Accept        = 'application/vnd.github+json'
}
$user = (Invoke-RestMethod -Uri 'https://api.github.com/user' -Headers $headers).login
"Authenticated as: $user"

try {
    $body = @{ name = $RepoName; private = $false; auto_init = $false } | ConvertTo-Json
    Invoke-RestMethod -Method Post -Uri 'https://api.github.com/user/repos' -Headers $headers -Body $body | Out-Null
    "Created repository: https://github.com/$user/$RepoName"
} catch {
    if ($_.Exception.Response.StatusCode.value__ -eq 422) {
        "Repository already exists, using it: https://github.com/$user/$RepoName"
    } else { throw }
}

$src = Split-Path -Parent $MyInvocation.MyCommand.Path
$work = Join-Path $env:TEMP 'simplepodcast-git-upload'
if (Test-Path $work) { Remove-Item -Path $work -Recurse -Force }
New-Item -ItemType Directory -Path $work | Out-Null

Get-ChildItem -Path $src -Force | Where-Object {
    $_.Name -notin @('build', '.gradle', '.kotlin', '.git', 'upload-to-github.ps1')
} | ForEach-Object { Copy-Item -Path $_.FullName -Destination $work -Recurse -Force }

Push-Location $work
try {
    git init -b main
    git config user.name $user
    git config user.email "$user@users.noreply.github.com"
    git add -A
    git commit -m 'Initial commit: SimplePodcast v1.3 (sanjiaotie)'
    $remote = "https://$Token@github.com/$user/$RepoName.git"
    git remote add origin $remote
    git push -u origin main
    "Pushed successfully: https://github.com/$user/$RepoName"
} finally {
    Pop-Location
}
