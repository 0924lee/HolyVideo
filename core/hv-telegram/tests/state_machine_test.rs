use std::collections::VecDeque;
use std::sync::{Arc, Mutex};

use hv_telegram::{
    DynamicTdJson, TdClientSession, TdEvent, TdJsonApi, TdRequestKind, TelegramConfig, TelegramError,
    TelegramPhase,
};
use serde_json::Value;

#[derive(Default)]
struct MockState {
    incoming: Mutex<VecDeque<String>>,
    sent: Mutex<Vec<(i32, String)>>,
    executed: Mutex<Vec<String>>,
    execute_reply: Mutex<Option<String>>,
    next_client_id: Mutex<i32>,
}

struct MockTdJson {
    state: Arc<MockState>,
}

impl MockTdJson {
    fn new() -> (Self, Arc<MockState>) {
        let state = Arc::new(MockState {
            next_client_id: Mutex::new(7),
            ..Default::default()
        });
        (Self { state: state.clone() }, state)
    }
}

impl TdJsonApi for MockTdJson {
    fn create_client_id(&self) -> Result<i32, TelegramError> {
        let mut guard = self.state.next_client_id.lock().unwrap();
        let id = *guard;
        *guard += 1;
        Ok(id)
    }

    fn send(&self, client_id: i32, request: &str) -> Result<(), TelegramError> {
        self.state
            .sent
            .lock()
            .unwrap()
            .push((client_id, request.to_string()));
        Ok(())
    }

    fn receive(&self, _timeout_seconds: f64) -> Result<Option<String>, TelegramError> {
        Ok(self.state.incoming.lock().unwrap().pop_front())
    }

    fn execute(&self, request: &str) -> Result<Option<String>, TelegramError> {
        self.state.executed.lock().unwrap().push(request.to_string());
        Ok(self.state.execute_reply.lock().unwrap().clone())
    }
}

fn push(state: &Arc<MockState>, value: Value) {
    state.incoming.lock().unwrap().push_back(value.to_string());
}

fn last_sent(state: &Arc<MockState>) -> Value {
    let guard = state.sent.lock().unwrap();
    let (_, text) = guard.last().expect("no request sent");
    serde_json::from_str(text).unwrap()
}

fn config() -> TelegramConfig {
    TelegramConfig::new(12345, "api-hash-value", "/tmp/td/db", "/tmp/td/files")
}

#[test]
fn auth_state_machine_walks_from_wait_tdlib_parameters_to_ready() {
    let (mock, state) = MockTdJson::new();
    let mut session = TdClientSession::new(Box::new(mock), config()).unwrap();
    assert_eq!(session.client_id(), 7);
    assert_eq!(session.phase(), TelegramPhase::Connecting);
    assert!(!session.is_ready());

    session.start().unwrap();
    let first = last_sent(&state);
    assert_eq!(first["@type"], "getAuthorizationState");
    assert_eq!(first["@extra"], "hv1");
    assert_eq!(session.pending_count(), 1);
    assert!(session.pump_once(0.1).unwrap().is_none());

    push(
        &state,
        serde_json::json!({
            "@type": "updateAuthorizationState",
            "authorization_state": {"@type": "authorizationStateWaitTdlibParameters"}
        }),
    );
    let outcome = session.pump_once(0.1).unwrap().unwrap();
    match outcome.event {
        TdEvent::AuthorizationState { state_name, phase } => {
            assert_eq!(state_name, "authorizationStateWaitTdlibParameters");
            assert_eq!(phase, Some(TelegramPhase::Connecting));
        }
        other => panic!("unexpected event: {:?}", other),
    }
    let params = last_sent(&state);
    assert_eq!(params["@type"], "setTdlibParameters");
    assert_eq!(params["api_id"], 12345);
    assert_eq!(params["api_hash"], "api-hash-value");
    assert_eq!(params["database_directory"], "/tmp/td/db");
    assert_eq!(params["files_directory"], "/tmp/td/files");
    assert_eq!(params["use_message_database"], true);
    assert_eq!(params["@extra"], "hv2");
    let params_extra = params["@extra"].as_str().unwrap().to_string();

    push(&state, serde_json::json!({"@type": "ok", "@extra": params_extra}));
    let outcome = session.pump_once(0.1).unwrap().unwrap();
    let completed = outcome.completed.expect("completion");
    assert_eq!(completed.kind, TdRequestKind::SetTdlibParameters);
    assert!(completed.result.is_ok());
    assert_eq!(session.pending_count(), 1);
    assert_eq!(session.phase(), TelegramPhase::Connecting);

    push(
        &state,
        serde_json::json!({
            "@type": "updateAuthorizationState",
            "authorization_state": {"@type": "authorizationStateWaitPhoneNumber"}
        }),
    );
    session.pump_once(0.1).unwrap().unwrap();
    assert_eq!(session.phase(), TelegramPhase::NeedPhone);

    let phone_extra = session.submit_phone("+8613800000000").unwrap();
    let phone = last_sent(&state);
    assert_eq!(phone["@type"], "setAuthenticationPhoneNumber");
    assert_eq!(phone["phone_number"], "+8613800000000");
    assert_eq!(phone["settings"]["@type"], "phoneNumberAuthenticationSettings");
    assert_eq!(phone["@extra"], phone_extra);

    // 阶段不匹配时拒绝提交
    assert!(session.submit_code("12345").is_err());

    push(
        &state,
        serde_json::json!({"@type": "updateAuthorizationState", "authorization_state": {"@type": "authorizationStateWaitCode"}}),
    );
    push(&state, serde_json::json!({"@type": "ok", "@extra": phone_extra}));
    session.pump_once(0.1).unwrap();
    let outcome = session.pump_once(0.1).unwrap().unwrap();
    assert_eq!(outcome.completed.unwrap().kind, TdRequestKind::SetPhoneNumber("+8613800000000".into()));

    let code_extra = session.submit_code(" 12345 ").unwrap();
    let code = last_sent(&state);
    assert_eq!(code["@type"], "checkAuthenticationCode");
    assert_eq!(code["code"], "12345");
    push(&state, serde_json::json!({"@type": "ok", "@extra": code_extra}));
    push(
        &state,
        serde_json::json!({"@type": "updateAuthorizationState", "authorization_state": {"@type": "authorizationStateReady"}}),
    );
    session.pump_once(0.1).unwrap();
    session.pump_once(0.1).unwrap();
    assert_eq!(session.phase(), TelegramPhase::Ready);
    assert!(session.is_ready());
}

#[test]
fn responses_correlate_extra_and_preserve_flood_errors() {
    let (mock, state) = MockTdJson::new();
    let mut session = TdClientSession::new(Box::new(mock), config()).unwrap();
    push(
        &state,
        serde_json::json!({"@type": "updateAuthorizationState", "authorization_state": {"@type": "authorizationStateReady"}}),
    );
    // 直接模拟 Ready 后读取历史
    session.pump_once(0.1).unwrap();
    assert!(session.is_ready());

    let extra = session.get_chat_history(-100123, 555, 100).unwrap();
    let sent = last_sent(&state);
    assert_eq!(sent["@type"], "getChatHistory");
    assert_eq!(sent["chat_id"], -100123);
    assert_eq!(sent["from_message_id"], 555);
    assert_eq!(sent["limit"], 100);
    assert_eq!(sent["offset"], 0);
    assert_eq!(sent["only_local"], false);
    assert_eq!(sent["@extra"], extra);
    assert!(session.get_chat_history(-100123, 0, 0).is_err());
    assert!(session.get_chat_history(-100123, 0, 101).is_err());

    push(
        &state,
        serde_json::json!({"@type": "error", "@extra": extra, "code": 420, "message": "FLOOD_WAIT_15"}),
    );
    let outcome = session.pump_once(0.1).unwrap().unwrap();
    match &outcome.event {
        TdEvent::Error { extra: event_extra, code, flood_wait, .. } => {
            assert_eq!(event_extra.as_deref(), Some(extra.as_str()));
            assert_eq!(*code, 420);
            assert_eq!(*flood_wait, Some(15));
        }
        other => panic!("unexpected event {:?}", other),
    }
    let completed = outcome.completed.unwrap();
    assert_eq!(completed.extra, extra);
    assert_eq!(
        completed.kind,
        TdRequestKind::GetChatHistory {
            chat_id: -100123,
            from_message_id: 555,
            limit: 100
        }
    );
    match completed.result.unwrap_err() {
        TelegramError::Tdlib { code, message } => {
            assert_eq!(code, 420);
            assert!(message.contains("FLOOD_WAIT_15"));
        }
        other => panic!("unexpected error {:?}", other),
    }
    assert!(session.last_error().is_some());
    assert_eq!(session.pending_count(), 0);
}

#[test]
fn other_authorization_phases_and_password_branches_emit_expected_requests() {
    let (mock, state) = MockTdJson::new();
    let mut session = TdClientSession::new(Box::new(mock), config()).unwrap();

    let set_phase = |session: &mut TdClientSession, state: &Arc<MockState>, name: &str| {
        push(
            state,
            serde_json::json!({"@type": "updateAuthorizationState", "authorization_state": {"@type": name}}),
        );
        session.pump_once(0.1).unwrap().unwrap();
    };

    set_phase(&mut session, &state, "authorizationStateWaitEmailAddress");
    assert_eq!(session.phase(), TelegramPhase::NeedEmail);
    session.submit_email("user@example.com").unwrap();
    assert_eq!(last_sent(&state)["@type"], "setAuthenticationEmailAddress");

    set_phase(&mut session, &state, "authorizationStateWaitEmailCode");
    session.submit_email_code("778899").unwrap();
    let sent = last_sent(&state);
    assert_eq!(sent["@type"], "checkAuthenticationEmailCode");
    assert_eq!(sent["code"]["@type"], "emailAddressAuthenticationCode");
    assert_eq!(sent["code"]["code"], "778899");
    session.resend_code().unwrap();
    assert_eq!(last_sent(&state)["@type"], "resendAuthenticationCode");

    set_phase(&mut session, &state, "authorizationStateWaitPassword");
    session.request_password_recovery().unwrap();
    assert_eq!(last_sent(&state)["@type"], "requestAuthenticationPasswordRecovery");
    session.submit_password_recovery_code("rc-1").unwrap();
    assert_eq!(last_sent(&state)["@type"], "checkAuthenticationPasswordRecoveryCode");
    session.submit_password("pw").unwrap();
    let sent = last_sent(&state);
    assert_eq!(sent["@type"], "checkAuthenticationPassword");
    assert_eq!(sent["password"], "pw");

    set_phase(&mut session, &state, "authorizationStateWaitOtherDeviceConfirmation");
    assert_eq!(session.phase(), TelegramPhase::NeedOtherDevice);
    set_phase(&mut session, &state, "authorizationStateClosed");
    assert_eq!(session.phase(), TelegramPhase::Closed);
    assert!(!session.is_ready());

    session.get_me().unwrap();
    assert_eq!(last_sent(&state)["@type"], "getMe");
    session.open_chat(-1).unwrap();
    assert_eq!(last_sent(&state)["@type"], "openChat");
    session.log_out().unwrap();
    assert_eq!(last_sent(&state)["@type"], "logOut");
}

#[test]
fn dynamic_loader_does_not_require_tdjson_present() {
    let error = DynamicTdJson::load("/definitely/not/here/libtdjson.so").err();
    assert!(error.is_some());
    let message = error.unwrap().to_string();
    assert!(message.contains("无法加载 TDLib 动态库"));
    // 编译与链接不依赖系统 TDLib；execute 通过 trait 在 mock 上也可用。
    let (mock, state) = MockTdJson::new();
    *state.execute_reply.lock().unwrap() = Some("{\"ok\":true}".to_string());
    assert_eq!(mock.execute("{}").unwrap().as_deref(), Some("{\"ok\":true}"));
    assert_eq!(state.executed.lock().unwrap().len(), 1);
}

#[test]
fn invalid_credentials_rejected_before_client_creation() {
    let (mock, state) = MockTdJson::new();
    let bad = TelegramConfig::new(0, "", "/tmp/db", "/tmp/files");
    let error = TdClientSession::new(Box::new(mock), bad).err().unwrap();
    assert!(error.to_string().contains("api_id"));
    assert!(state.sent.lock().unwrap().is_empty());
}
