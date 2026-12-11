# Renders docs/architecture/*.puml to SVG next to each source.
# Needs Java (17+) and tools/plantuml/plantuml.jar (not committed); Graphviz is used when installed,
# otherwise PlantUML's built-in layout (smetana) is used.
#   .\tools\render-diagrams.ps1            # SVG
#   .\tools\render-diagrams.ps1 -Png       # SVG and PNG
param([switch]$Png)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$jar = if ($env:PLANTUML_JAR) { $env:PLANTUML_JAR } else { Join-Path $root 'tools/plantuml/plantuml.jar' }
if (-not (Test-Path $jar)) {
    Write-Error "PlantUML jar not found at $jar. Put plantuml.jar (https://github.com/plantuml/plantuml/releases, tested with 1.2026.7) there, or set PLANTUML_JAR."
}
$dir = Join-Path $root 'docs/architecture'
$layout = @()
if (-not (Get-Command dot -ErrorAction SilentlyContinue)) { $layout = @('-Playout=smetana') }
$formats = @('-tsvg') + $(if ($Png) { @('-tpng') } else { @() })
foreach ($f in $formats) {
    & java -jar $jar -charset UTF-8 $f @layout -failfast2 (Join-Path $dir '*.puml')
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}
Write-Host "Rendered diagrams in $dir"
