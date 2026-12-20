use std::collections::BTreeMap;
use std::io::Read;
use std::time::Duration;

use hv_plugin::{HostHttpClient, HostHttpError, HostHttpRequest, HostHttpResponse};
use hv_xcollect::{XCollectError, XHttpResult, XTransport};
use hv_pikpak::{PikPakError, PikPakHttp, PikPakHttpRequest, PikPakHttpResponse};

const MAX_BODY: usize = 8 * 1024 * 1024;

/// 基于 ureq（rustls）的真实 HTTP 客户端，供 FFI 会话注入插件/X/PikPak 运行时。
pub struct UreqHostHttp;

impl HostHttpClient for UreqHostHttp {
    fn request(&self, request: &HostHttpRequest) -> Result<HostHttpResponse, HostHttpError> {
        let agent = ureq::AgentBuilder::new()
            .timeout_connect(Duration::from_secs(15))
            .timeout_read(Duration::from_millis(request.timeout_ms.clamp(1_000, 120_000)))
            .timeout_write(Duration::from_secs(30))
            .redirects(if request.follow_redirects { 5 } else { 0 })
            .build();
        let mut req = agent.request(&request.method, &request.url);
        for (name, value) in &request.headers {
            req = req.set(name, value);
        }
        let result = match request.body.as_ref() {
            Some(body) if request.method != "GET" && request.method != "HEAD" => {
                req.send_bytes(body)
            }
            _ => req.call(),
        };
        let response = match result {
            Ok(response) => response,
            Err(ureq::Error::Status(_, response)) => response,
            Err(ureq::Error::Transport(error)) => {
                return Err(HostHttpError::network(error.to_string()));
            }
        };
        let status = response.status() as u16;
        let final_url = response.get_url().to_string();
        let mut headers = BTreeMap::new();
        for name in response.headers_names() {
            if let Some(value) = response.header(&name) {
                headers.insert(name.to_lowercase(), value.to_string());
            }
        }
        let mut reader = response.into_reader();
        let mut body = Vec::new();
        reader
            .by_ref()
            .take((MAX_BODY + 1) as u64)
            .read_to_end(&mut body)
            .map_err(|error| HostHttpError::network(error.to_string()))?;
        if body.len() > MAX_BODY {
            return Err(HostHttpError::message("响应过大"));
        }
        Ok(HostHttpResponse {
            status,
            url: final_url,
            headers,
            body,
        })
    }
}

pub struct UreqXTransport;

impl XTransport for UreqXTransport {
    fn get(
        &self,
        url: &str,
        headers: &std::collections::HashMap<String, String>,
    ) -> Result<XHttpResult, XCollectError> {
        let agent = ureq::AgentBuilder::new()
            .timeout_connect(Duration::from_secs(20))
            .timeout_read(Duration::from_secs(30))
            .redirects(0)
            .build();
        let mut req = agent.get(url);
        for (name, value) in headers {
            req = req.set(name, value);
        }
        let result = req.call();
        let response = match result {
            Ok(response) => response,
            Err(ureq::Error::Status(_, response)) => response,
            Err(ureq::Error::Transport(error)) => {
                return Err(XCollectError::new(format!("网络错误：{}", error)));
            }
        };
        let code = response.status() as i32;
        let mut text = String::new();
        response
            .into_reader()
            .take(4_000_001)
            .read_to_string(&mut text)
            .map_err(|error| XCollectError::new(format!("网络错误：{}", error)))?;
        if text.chars().count() > 4_000_000 {
            text = text.chars().take(4_000_000).collect();
        }
        Ok(XHttpResult::new(code, text))
    }
}

pub struct UreqPikPakHttp;

impl PikPakHttp for UreqPikPakHttp {
    fn send(&self, request: &PikPakHttpRequest) -> Result<PikPakHttpResponse, PikPakError> {
        let agent = ureq::AgentBuilder::new()
            .timeout_connect(Duration::from_secs(15))
            .timeout_read(Duration::from_secs(30))
            .timeout_write(Duration::from_secs(30))
            .redirects(5)
            .build();
        let mut req = agent.request(&request.method, &request.url);
        for (name, value) in &request.headers {
            if !value.is_empty() {
                req = req.set(name, value);
            }
        }
        let result = match request.body.as_ref() {
            Some(body) if request.method != "GET" && request.method != "HEAD" => {
                req.send_bytes(body)
            }
            _ => req.call(),
        };
        let response = match result {
            Ok(response) => response,
            Err(ureq::Error::Status(_, response)) => response,
            Err(ureq::Error::Transport(error)) => {
                return Err(PikPakError::network(error.to_string()));
            }
        };
        let status = response.status() as i32;
        let url = response.get_url().to_string();
        let mut headers = BTreeMap::new();
        for name in response.headers_names() {
            if let Some(value) = response.header(&name) {
                headers.insert(name.to_lowercase(), value.to_string());
            }
        }
        let mut body = Vec::new();
        response
            .into_reader()
            .take(8 * 1024 * 1024)
            .read_to_end(&mut body)
            .map_err(|error| PikPakError::network(error.to_string()))?;
        Ok(PikPakHttpResponse {
            status,
            url,
            headers,
            body,
        })
    }
}
