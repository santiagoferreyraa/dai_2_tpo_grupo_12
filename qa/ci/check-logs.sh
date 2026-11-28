#!/usr/bin/env bash
# Revisión de logs (QA-08, eje D): que ningún log de los backends ni de los simuladores tenga
# tokens, credenciales ni datos personales.
#
# Lo corre el job de ZAP del QA nocturno después del escaneo, sobre los logs de esa corrida: es el
# momento en que los backends recibieron más pedidos hostiles (tokens alterados, inyecciones,
# cuerpos con datos de tarjeta). A mano, con el sistema levantado por start-stack.sh:
#
#   bash qa/ci/check-logs.sh            # revisa qa/ci/logs/*.log
#   bash qa/ci/check-logs.sh otra/carpeta
#
# Sale con 1 si encuentra algo, y muestra cada línea con el valor tapado. Qué busca:
#   - un JWT (tres partes en base64url que empiezan con eyJ) o una cabecera "Bearer ...";
#   - la contraseña que Spring Boot genera e imprime cuando un módulo no declara usuarios;
#   - una dirección de email;
#   - un número de tarjeta: 13 a 19 dígitos seguidos que además pasan el dígito verificador
#     (Luhn), como pide la app al dar de alta una tarjeta. Solo en los logs por donde puede pasar
#     uno: integration (el alta de tarjetas) y la pasarela. En los demás, ZAP prueba ids enormes
#     en las rutas, que quedan en el log de un "no existe" y 1 de cada 10 pasa Luhn de casualidad.

set -uo pipefail

DIR="${1:-qa/ci/logs}"
if ! ls "$DIR"/*.log >/dev/null 2>&1; then
  echo "No hay logs en $DIR" >&2
  exit 2
fi

# Cada patrón abarca el valor entero, porque lo que coincide se tapa antes de mostrarlo: el job
# no puede repetir en su salida lo que encontró.
declare -A PATTERNS=(
  ["JWT"]='eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]*'
  ["Cabecera Bearer"]='[Bb]earer +[A-Za-z0-9._~+/-]{8,}'
  ["Contraseña generada por Spring"]='Using generated security password.*'
  ["Email"]='[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}'
)

found=0
mask() { # tapa todo lo que se busca, no solo lo de la categoría reportada
  local text="$1" p
  for p in "${PATTERNS[@]}" '[0-9]{13,19}'; do
    text=$(printf '%s\n' "$text" | sed -E "s/$p/<TAPADO>/g")
  done
  printf '%s\n' "$text"
}
report() { # nombre, líneas encontradas (archivo:línea:texto)
  found=1
  echo "✗ $1"
  mask "$2" | cut -c1-200 | head -20
}

for name in "${!PATTERNS[@]}"; do
  pattern="${PATTERNS[$name]}"
  hits=$(grep -EHn -- "$pattern" "$DIR"/*.log || true)
  if [ -n "$hits" ]; then report "$name" "$hits"; else echo "✓ $name: nada"; fi
done

# Tarjetas: candidatos de 13 a 19 dígitos, y de esos solo los que pasan Luhn.
CARD_LOGS=$(ls "$DIR"/integration.log "$DIR"/gateway.log 2>/dev/null || true)
luhn_hits=$( [ -n "$CARD_LOGS" ] && grep -EHn -- '[0-9]{13,19}' $CARD_LOGS | awk '
  function luhn(n,   i, d, sum, alt) {
    sum = 0; alt = 0
    for (i = length(n); i >= 1; i--) {
      d = substr(n, i, 1) + 0
      if (alt) { d *= 2; if (d > 9) d -= 9 }
      sum += d; alt = !alt
    }
    return sum % 10 == 0
  }
  {
    line = $0
    while (match(line, /[0-9]+/)) {
      n = substr(line, RSTART, RLENGTH)
      if (RLENGTH >= 13 && RLENGTH <= 19 && luhn(n)) { print $0; break }
      line = substr(line, RSTART + RLENGTH)
    }
  }' || true)
if [ -n "$luhn_hits" ]; then
  report "Número de tarjeta" "$luhn_hits"
else
  echo "✓ Número de tarjeta: nada"
fi

if [ "$found" -ne 0 ]; then
  echo
  echo "Hay datos sensibles en los logs. Ver arriba en qué archivo y línea."
  exit 1
fi
echo
echo "Logs limpios: $(ls "$DIR"/*.log | wc -l) archivos, $(cat "$DIR"/*.log | wc -l) líneas."
