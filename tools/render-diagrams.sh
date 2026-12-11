#!/usr/bin/env sh
# Renders docs/architecture/*.puml to SVG next to each source (add --png for PNG too).
# Needs Java (17+) and tools/plantuml/plantuml.jar (not committed); Graphviz is used when installed,
# otherwise PlantUML's built-in layout (smetana) is used.
set -e
root=$(cd "$(dirname "$0")/.." && pwd)
jar=${PLANTUML_JAR:-$root/tools/plantuml/plantuml.jar}
if [ ! -f "$jar" ]; then
  echo "PlantUML jar not found at $jar. Put plantuml.jar (https://github.com/plantuml/plantuml/releases, tested with 1.2026.7) there, or set PLANTUML_JAR." >&2
  exit 1
fi
layout=""
command -v dot >/dev/null 2>&1 || layout="-Playout=smetana"
formats="-tsvg"
[ "$1" = "--png" ] && formats="-tsvg -tpng"
for f in $formats; do
  java -jar "$jar" -charset UTF-8 "$f" $layout -failfast2 "$root/docs/architecture/*.puml"
done
echo "Rendered diagrams in $root/docs/architecture"
