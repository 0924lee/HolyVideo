use std::sync::mpsc::{self, Sender};
use std::sync::Arc;
use std::thread::JoinHandle;

use hv_plugin::{HostHttpClient, ParkEngine, PluginError};
use serde_json::Value;

enum PluginCommand {
    Invoke {
        path: String,
        args: Value,
        reply: Sender<Result<Value, PluginError>>,
    },
}

/// 一个独立的插件工作线程：rquickjs/Context 不跨线程共享，FFI 句柄可安全地处在
/// `Mutex<Session>` 中，由工作线程串行执行脚本。
pub struct PluginWorker {
    tx: Option<Sender<PluginCommand>>,
    thread: Option<JoinHandle<()>>,
    manifest: Value,
}

impl PluginWorker {
    pub fn spawn(
        key: &str,
        script: String,
        http: Arc<dyn HostHttpClient>,
    ) -> Result<Self, PluginError> {
        let (tx, rx) = mpsc::channel::<PluginCommand>();
        let (ready_tx, ready_rx) = mpsc::channel::<Result<Value, PluginError>>();
        let key_owned = key.to_string();
        let thread = std::thread::Builder::new()
            .name(format!("hv-plugin-{}", key))
            .spawn(move || {
                let mut engine = match ParkEngine::new(&key_owned, &script, http) {
                    Ok(engine) => engine,
                    Err(error) => {
                        let _ = ready_tx.send(Err(error));
                        return;
                    }
                };
                let manifest = match engine.setup() {
                    Ok(manifest) => manifest,
                    Err(error) => {
                        let _ = ready_tx.send(Err(error));
                        return;
                    }
                };
                if ready_tx.send(Ok(manifest)).is_err() {
                    return;
                }
                while let Ok(command) = rx.recv() {
                    match command {
                        PluginCommand::Invoke { path, args, reply } => {
                            let _ = reply.send(engine.invoke(&path, &args));
                        }
                    }
                }
            })
            .map_err(|error| PluginError::script(format!("启动插件线程失败：{}", error)))?;
        let manifest = ready_rx
            .recv()
            .map_err(|_| PluginError::script("插件线程已退出。"))??;
        Ok(Self {
            tx: Some(tx),
            thread: Some(thread),
            manifest,
        })
    }

    pub fn manifest(&self) -> &Value {
        &self.manifest
    }


    pub fn invoke(&self, path: &str, args: Value) -> Result<Value, PluginError> {
        let (reply, rx) = mpsc::channel();
        self.tx
            .as_ref()
            .ok_or_else(|| PluginError::script("插件线程已退出。"))?
            .send(PluginCommand::Invoke {
                path: path.to_string(),
                args,
                reply,
            })
            .map_err(|_| PluginError::script("插件线程已退出。"))?;
        rx.recv()
            .map_err(|_| PluginError::script("插件线程已退出。"))?
    }
}

impl Drop for PluginWorker {
    fn drop(&mut self) {
        // 先丢弃发送端让工作线程的 recv 结束，再等待线程释放 QuickJS Runtime。
        self.tx.take();
        if let Some(thread) = self.thread.take() {
            let _ = thread.join();
        }
    }
}
