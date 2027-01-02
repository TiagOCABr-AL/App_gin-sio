//! Ponte JNI: uma única função nativa, `Nativo.chamar(operação, argumentos)`, com argumentos e resultado no formato
//! binário de `codec`. As operações estão em [`ops`].

mod ops;

use std::cell::RefCell;
use std::panic::{AssertUnwindSafe, catch_unwind};
use std::sync::Once;

use jni_sys::{JNIEnv, jbyteArray, jclass, jint, jsize};

thread_local! {
    /// Argumentos e resultado da chamada, reaproveitados entre chamadas.
    static MEMORIA: RefCell<(Vec<u8>, Vec<u8>)> = const { RefCell::new((Vec::new(), Vec::new())) };
}

thread_local! {
    /// Onde e porquê falhou a última operação desta thread (vai na exceção).
    static FALHA: RefCell<String> = const { RefCell::new(String::new()) };
}

/// Acima disto a memória não fica guardada para a chamada seguinte.
const MAX_GUARDADO: usize = 1 << 20;

/// # Safety
/// Só é chamada pela máquina virtual, com um `env` válido e `args` com pelo menos `n` bytes.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_pt_bigorna_core_nativo_Nativo_chamar(
    env: *mut JNIEnv, _: jclass, op: jint, args: jbyteArray, n: jsize,
) -> jbyteArray {
    static INICIO: Once = Once::new();
    INICIO.call_once(|| std::panic::set_hook(Box::new(|i| FALHA.set(i.to_string()))));
    let f = unsafe { &(**env).v1_6 };
    let (mut entrada, mut saida) = MEMORIA.take();
    entrada.resize(n as usize, 0);
    saida.clear();
    unsafe { (f.GetByteArrayRegion)(env, args, 0, n, entrada.as_mut_ptr().cast()) };
    let r = catch_unwind(AssertUnwindSafe(|| ops::executar(op, &entrada, &mut saida)));
    let out = match r {
        Ok(()) => unsafe {
            let out = (f.NewByteArray)(env, saida.len() as jsize);
            if !out.is_null() {
                (f.SetByteArrayRegion)(env, out, 0, saida.len() as jsize, saida.as_ptr().cast());
            }
            out
        },
        Err(_) => {
            let msg = format!("Erro na lógica nativa (operação {op}): {}\0", FALHA.take().replace('\0', " "));
            unsafe {
                let classe = (f.FindClass)(env, c"java/lang/IllegalStateException".as_ptr());
                if !classe.is_null() {
                    (f.ThrowNew)(env, classe, msg.as_ptr().cast());
                }
            }
            std::ptr::null_mut()
        }
    };
    if entrada.capacity() + saida.capacity() <= MAX_GUARDADO {
        MEMORIA.set((entrada, saida));
    }
    out
}
