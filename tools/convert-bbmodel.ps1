param(
    [Parameter(Mandatory = $true)][string]$InputFile,
    [Parameter(Mandatory = $true)][string]$OutputDirectory,
    [string]$StyleId = "example:my_doll",
    [string]$StyleName = "My Totem Doll",
    [string]$Texture = "textures/base.png",
    [string]$BaseTexture,
    [string[]]$TextureOverride = @(),
    [switch]$Skin
)

$ErrorActionPreference = "Stop"
$modelArgs = @($InputFile, $OutputDirectory, "--id", $StyleId, "--name", $StyleName, "--base-output", $Texture)
if ($BaseTexture) { $modelArgs += @("--base", $BaseTexture) }
foreach ($override in $TextureOverride) { $modelArgs += @("--texture", $override) }
if ($Skin) { $modelArgs += "--skin" }
& node (Join-Path $PSScriptRoot "convert-model.mjs") @modelArgs
if ($LASTEXITCODE -ne 0) { throw "Model conversion failed (exit code $LASTEXITCODE)" }
