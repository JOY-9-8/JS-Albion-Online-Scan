import Foundation
import UIKit

public struct VipPlanInfo: Identifiable {
    public let id: String
    public let name: String
    public let priceVnd: Int
    public let description: String
}

public struct VipAuthState {
    public var username: String = ""
    public var token: String = ""
    public var active: Bool = false
    public var expiresAtMs: Int64 = 0
    public var remainingText: String = "Expired"
}

public enum AppI18n {
    public static func t(_ lang: String, _ key: String) -> String {
        let l = (lang == "vi" || lang == "zh") ? lang : "en"
        return table[l]?[key] ?? table["en"]?[key] ?? key
    }

    private static let table: [String: [String: String]] = [
        "en": [
            "login_title": "JS TOOL · VIP Login",
            "username": "Username",
            "password": "Password",
            "login_btn": "Sign In",
            "register_hint": "Register & buy VIP at js-albion-online-scan-8vfd.onrender.com",
            "tab_home": "Home",
            "tab_settings": "Settings",
            "tab_guide": "Guide",
            "start": "Start",
            "stop": "Stop",
            "copy_dps": "Copy DPS",
            "copy_inspect": "Copy Inspect",
            "save_settings": "Save Settings",
            "logout": "Sign Out",
            "guide_body": "JS TOOL is a passive statistics & analysis companion for Albion Online (Android, iOS, PC). It only reads passive network traffic, never modifies game files, has no radar/auto-inspect/macro."
        ],
        "vi": [
            "login_title": "JS TOOL · Đăng nhập VIP",
            "username": "Tên đăng nhập",
            "password": "Mật khẩu",
            "login_btn": "Đăng nhập",
            "register_hint": "Đăng ký & mua VIP tại js-albion-online-scan-8vfd.onrender.com",
            "tab_home": "Trang chủ",
            "tab_settings": "Cài đặt",
            "tab_guide": "Hướng dẫn",
            "start": "Start",
            "stop": "Dừng",
            "copy_dps": "Copy DPS",
            "copy_inspect": "Copy Inspect",
            "save_settings": "Lưu cài đặt",
            "logout": "Đăng xuất",
            "guide_body": "JS TOOL là công cụ thống kê & phân tích dữ liệu bị động cho Albion Online (Android, iOS, PC). Không can thiệp tệp game, không radar, không auto-inspect, không macro."
        ],
        "zh": [
            "login_title": "JS TOOL · VIP 登录",
            "username": "用户名",
            "password": "密码",
            "login_btn": "登录",
            "register_hint": "请在 js-albion-online-scan-8vfd.onrender.com 注册与购买 VIP",
            "tab_home": "首页",
            "tab_settings": "设置",
            "tab_guide": "指南",
            "start": "Start",
            "stop": "停止",
            "copy_dps": "复制 DPS",
            "copy_inspect": "复制 Inspect",
            "save_settings": "保存设置",
            "logout": "退出登录",
            "guide_body": "JS TOOL 是一款被动数据分析工具，支持 Android、iOS 和 PC。仅被动读取网络数据，不修改游戏文件，无雷达/自动检查/宏。"
        ]
    ]
}

public final class AuthService: ObservableObject {
    public static let shared = AuthService()
    private let baseUrl = "https://js-albion-online-scan-8vfd.onrender.com"
    private let defaults = UserDefaults.standard

    @Published public var state = VipAuthState()
    @Published public var plans: [VipPlanInfo] = []
    @Published public var statusMessage: String = ""

    public var deviceId: String {
        if let saved = defaults.string(forKey: "js_device_id"), !saved.isEmpty {
            return saved
        }
        let id = UIDevice.current.identifierForVendor?.uuidString ?? UUID().uuidString
        defaults.set(id, forKey: "js_device_id")
        return id
    }

    private init() {
        let u = defaults.string(forKey: "js_username") ?? ""
        let t = defaults.string(forKey: "js_token") ?? ""
        if !t.isEmpty {
            state.username = u
            state.token = t
            refreshStatus()
        }
    }

    public func login(username: String, password: String, completion: @escaping (Bool, String) -> Void) {
        postJson("/api/albion-auth/login", body: [
            "username": username.trimmingCharacters(in: .whitespacesAndNewlines),
            "password": password,
            "deviceId": deviceId,
            "deviceName": UIDevice.current.name
        ]) { [weak self] ok, json, err in
            guard let self = self else { return }
            if ok, let json = json {
                let tok = json["token"] as? String ?? ""
                let user = json["username"] as? String ?? username
                self.defaults.set(user, forKey: "js_username")
                self.defaults.set(tok, forKey: "js_token")
                DispatchQueue.main.async {
                    self.state.username = user
                    self.state.token = tok
                    self.applyUserDict(json["user"] as? [String: Any])
                    completion(true, "OK")
                }
            } else {
                DispatchQueue.main.async { completion(false, err) }
            }
        }
    }

    public func refreshStatus() {
        guard !state.token.isEmpty else { return }
        var req = URLRequest(url: URL(string: "\(baseUrl)/api/albion-auth/status")!)
        req.setValue("Bearer \(state.token)", forHTTPHeaderField: "Authorization")
        req.setValue(deviceId, forHTTPHeaderField: "x-device-id")
        URLSession.shared.dataTask(with: req) { [weak self] data, _, _ in
            guard let self = self, let data = data,
                  let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
                  (json["ok"] as? Bool) == true else { return }
            DispatchQueue.main.async {
                self.applyUserDict(json["user"] as? [String: Any])
            }
        }.resume()
    }

    public func redeemKey(_ key: String, completion: @escaping (Bool, String) -> Void) {
        postJson("/api/albion-auth/redeem-key", body: ["key": key.trimmingCharacters(in: .whitespacesAndNewlines)], bearer: state.token) { [weak self] ok, json, err in
            DispatchQueue.main.async {
                if ok {
                    self?.applyUserDict(json?["user"] as? [String: Any])
                    completion(true, json?["message"] as? String ?? "VIP Activated!")
                } else {
                    completion(false, err)
                }
            }
        }
    }

    public func changePassword(oldPassword: String, newPassword: String, completion: @escaping (Bool, String) -> Void) {
        postJson("/api/albion-auth/change-password", body: ["oldPassword": oldPassword, "newPassword": newPassword], bearer: state.token) { ok, json, err in
            DispatchQueue.main.async {
                completion(ok, ok ? (json?["message"] as? String ?? "OK") : err)
            }
        }
    }

    public func loadPlans() {
        guard let url = URL(string: "\(baseUrl)/api/payments/plans") else { return }
        URLSession.shared.dataTask(with: url) { [weak self] data, _, _ in
            guard let data = data,
                  let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
                  let arr = json["plans"] as? [[String: Any]] else { return }
            let mapped = arr.compactMap { p -> VipPlanInfo? in
                guard let id = p["id"] as? String, let name = p["name"] as? String else { return nil }
                return VipPlanInfo(
                    id: id,
                    name: name,
                    priceVnd: (p["priceVnd"] as? NSNumber)?.intValue ?? 0,
                    description: p["description"] as? String ?? ""
                )
            }
            DispatchQueue.main.async { self?.plans = mapped }
        }.resume()
    }

    public func logout() {
        defaults.removeObject(forKey: "js_token")
        state = VipAuthState()
    }

    private func applyUserDict(_ user: [String: Any]?) {
        guard let u = user else { return }
        let active = (u["vipActive"] as? Bool) ?? false
        let exp = (u["vipExpiresAtMs"] as? NSNumber)?.int64Value ?? 0
        state.active = active
        state.expiresAtMs = exp
        if active && exp > 0 {
            let remMs = max(0, exp - Int64(Date().timeIntervalSince1970 * 1000))
            let days = remMs / 86_400_000
            let hrs = (remMs % 86_400_000) / 3_600_000
            state.remainingText = "\(days)d \(hrs)h"
        } else {
            state.remainingText = "Expired"
        }
    }

    private func postJson(_ path: String, body: [String: Any], bearer: String = "", completion: @escaping (Bool, [String: Any]?, String) -> Void) {
        guard let url = URL(string: "\(baseUrl)\(path)") else { return }
        var req = URLRequest(url: url)
        req.httpMethod = "POST"
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        if !bearer.isEmpty { req.setValue("Bearer \(bearer)", forHTTPHeaderField: "Authorization") }
        req.httpBody = try? JSONSerialization.data(withJSONObject: body)
        URLSession.shared.dataTask(with: req) { data, resp, error in
            if let error = error {
                completion(false, nil, error.localizedDescription)
                return
            }
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
            let json = data.flatMap { try? JSONSerialization.jsonObject(with: $0) as? [String: Any] }
            if (200...299).contains(code) && ((json?["ok"] as? Bool) ?? true) {
                completion(true, json, "")
            } else {
                completion(false, json, (json?["error"] as? String) ?? "HTTP \(code)")
            }
        }.resume()
    }
}
