/** Mismo minimo historico y limite tecnico de BCrypt que el backend; no recorta el valor. */
function soloEspaciosJava(valor) {
  return [...valor].every(caracter => {
    const c = caracter.codePointAt(0);
    return (c >= 0x09 && c <= 0x0d) || (c >= 0x1c && c <= 0x20)
      || c === 0x1680 || (c >= 0x2000 && c <= 0x2006)
      || (c >= 0x2008 && c <= 0x200a) || c === 0x2028 || c === 0x2029
      || c === 0x205f || c === 0x3000;
  });
}

export function errorPasswordNueva(valor) {
  return typeof valor !== 'string' || soloEspaciosJava(valor) || valor.length < 8 || new TextEncoder().encode(valor).length > 72
    ? 'Usá al menos 8 caracteres y como máximo 72 bytes UTF-8 (acentos y otros símbolos pueden ocupar más de un byte).'
    : '';
}
