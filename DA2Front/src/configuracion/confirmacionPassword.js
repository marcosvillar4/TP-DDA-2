import { validarCambioPassword } from './password.js';

/** El diálogo no muestra credenciales ni las recibe en sus opciones. El control cubre diálogo y PATCH. */
export async function confirmarCambioPassword({ datos, dialogo, control, ejecutar, onEstado }) {
  if (control.current) return { omitido: true };
  const campos = validarCambioPassword(datos);
  if (Object.keys(campos).length) {
    throw Object.assign(new Error('Revisá los datos antes de guardar.'), { campos });
  }

  control.current = true;
  try {
    onEstado('confirmando');
    const respuesta = await dialogo.fire({
      title: 'Confirmar cambio de contraseña',
      text: 'Tu contraseña se actualizará y tu sesión actual se cerrará después de que el cambio se guarde correctamente.',
      icon: 'warning',
      showCancelButton: true,
      cancelButtonText: 'Cancelar',
      confirmButtonText: 'Confirmar cambio',
      focusCancel: true,
      returnFocus: true,
      allowEscapeKey: true,
      allowOutsideClick: false,
      buttonsStyling: false,
      customClass: {
        popup: 'config-password-confirm',
        title: 'config-password-confirm-title',
        htmlContainer: 'config-password-confirm-text',
        actions: 'config-password-confirm-actions',
        cancelButton: 'config-button',
        confirmButton: 'config-button config-button-primary',
      },
    });
    if (!respuesta.isConfirmed) return { cancelado: true };
    // El diálogo ya está cerrado: durante la red no hay una cancelación que aparente revertirla.
    onEstado('procesando');
    return { confirmado: true, resultado: await ejecutar() };
  } finally {
    control.current = false;
    onEstado('reposo');
  }
}
