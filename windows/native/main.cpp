// A1 Decoration Admin - native Windows app (Win32 + WinHTTP).
// No Electron, no WebView, no embedded browser. Talks directly to the
// A1 Decoration store API over HTTPS, same as the native Android admin app.
#define WIN32_LEAN_AND_MEAN
#define _WIN32_WINNT 0x0A00
#define NOMINMAX
#include <windows.h>
#include <windowsx.h>
#include <winhttp.h>
#include <commctrl.h>
#include <shellapi.h>
#include <commdlg.h>
#include <wincrypt.h>
#include <objidl.h>
#include <gdiplus.h>
#include <string>
#include <vector>
#include <memory>
#include <algorithm>
#include <cmath>
#include <cstring>
#include <cstdlib>
#include <map>
#include <atomic>

using std::string;
using std::wstring;
using std::vector;

// ------------------------------------------------------------------ config
// API lives on the Worker (same base the web store/admin use);
// the public storefront short link is a1decor.pages.dev.
[[maybe_unused]] static const char* kApiBaseUtf8 = "https://a1-decoration-store.bharadwajrudraksh22-f35.workers.dev";
static const wchar_t* kApiHost     = L"a1-decoration-store.bharadwajrudraksh22-f35.workers.dev";
static const wchar_t* kLiveSite    = L"https://a1decor.pages.dev";
static const wchar_t* kAppTitle    = L"A1 Decoration Admin";
static const wchar_t* kVersionText = L"A1 Decoration Admin v2.0 (Native Windows)";

// ------------------------------------------------------------------ palette
struct Palette {
    COLORREF primary, primaryDark, bg, card, text, muted, border, soft, green, red, sidebarTop, sidebarBottom;
};
static Palette palLight = {
    RGB(244,51,151),   // #F43397 primary pink
    RGB(201,24,114),   // #C91872 dark pink
    RGB(255,245,250),  // #FFF5FA background
    RGB(255,255,255),  // card
    RGB(43,18,32),     // text
    RGB(138,90,114),   // muted
    RGB(246,207,226),  // border
    RGB(255,231,242),  // soft pink
    RGB(27,158,87),    // green
    RGB(217,45,32),    // red
    RGB(244,75,163),   // sidebar gradient top  #F44BA3
    RGB(201,24,114)    // sidebar gradient bottom
};
static Palette palDark = {
    RGB(244,51,151), RGB(255,156,203), RGB(29,15,24), RGB(44,23,36),
    RGB(255,243,249), RGB(216,169,196), RGB(74,36,57), RGB(58,29,46),
    RGB(74,222,150), RGB(255,120,110), RGB(120,20,74), RGB(74,10,46)
};
static bool g_dark = false;
static const Palette& P() { return g_dark ? palDark : palLight; }
static HBRUSH g_brBg = nullptr, g_brCard = nullptr, g_brSoft = nullptr, g_brWhite = nullptr;
static void rebuildBrushes() {
    if (g_brBg) DeleteObject(g_brBg);
    if (g_brCard) DeleteObject(g_brCard);
    if (g_brSoft) DeleteObject(g_brSoft);
    if (g_brWhite) DeleteObject(g_brWhite);
    g_brBg = CreateSolidBrush(P().bg);
    g_brCard = CreateSolidBrush(P().card);
    g_brSoft = CreateSolidBrush(P().soft);
    g_brWhite = CreateSolidBrush(RGB(255,255,255));
}
static COLORREF lerpColor(COLORREF a, COLORREF b, double t) {
    int r = (int)(GetRValue(a) + (GetRValue(b) - GetRValue(a)) * t);
    int g = (int)(GetGValue(a) + (GetGValue(b) - GetGValue(a)) * t);
    int bl = (int)(GetBValue(a) + (GetBValue(b) - GetBValue(a)) * t);
    return RGB(r, g, bl);
}

// ------------------------------------------------------------------ strings
static wstring utf8ToWide(const string& s) {
    if (s.empty()) return L"";
    int n = MultiByteToWideChar(CP_UTF8, 0, s.data(), (int)s.size(), nullptr, 0);
    wstring out(n, L'\0');
    MultiByteToWideChar(CP_UTF8, 0, s.data(), (int)s.size(), &out[0], n);
    return out;
}
static string wideToUtf8(const wstring& s) {
    if (s.empty()) return "";
    int n = WideCharToMultiByte(CP_UTF8, 0, s.data(), (int)s.size(), nullptr, 0, nullptr, nullptr);
    string out(n, '\0');
    WideCharToMultiByte(CP_UTF8, 0, s.data(), (int)s.size(), &out[0], n, nullptr, nullptr);
    return out;
}
static wstring trim(const wstring& s) {
    size_t a = 0, b = s.size();
    while (a < b && iswspace(s[a])) a++;
    while (b > a && iswspace(s[b - 1])) b--;
    return s.substr(a, b - a);
}
static wstring lowerW(wstring s) {
    for (auto& c : s) c = towlower(c);
    return s;
}
static wstring jsonEscape(const wstring& s) {
    wstring out;
    for (wchar_t c : s) {
        switch (c) {
            case L'"': out += L"\\\""; break;
            case L'\\': out += L"\\\\"; break;
            case L'\n': out += L"\\n"; break;
            case L'\r': out += L"\\r"; break;
            case L'\t': out += L"\\t"; break;
            default:
                if (c < 0x20) { wchar_t buf[8]; swprintf(buf, 8, L"\\u%04x", c); out += buf; }
                else out += c;
        }
    }
    return out;
}
static wstring money(long long v) {
    bool neg = v < 0; if (neg) v = -v;
    wstring digits = std::to_wstring(v), out;
    int n = (int)digits.size();
    for (int i = 0; i < n; i++) {
        int rem = n - i;
        out += digits[i];
        if (rem > 1 && (rem == 4 || (rem > 4 && (rem % 2) == 0))) out += L',';
    }
    return wstring(neg ? L"-" : L"") + L"\u20B9" + out; // rupee sign
}
static long long parseMoneyEdit(const wstring& s) {
    wstring d;
    for (wchar_t c : s) if (iswdigit(c)) d += c;
    if (d.empty()) return 0;
    try { return std::stoll(d); } catch (...) { return 0; }
}

// ------------------------------------------------------------------ mini JSON
struct Json {
    enum Type { Null, Bool, Num, Str, Arr, Obj } type = Null;
    bool b = false;
    double num = 0;
    wstring str;
    vector<Json> arr;
    vector<std::pair<wstring, Json>> obj;
    const Json* get(const wchar_t* key) const {
        if (type != Obj) return nullptr;
        for (auto& kv : obj) if (kv.first == key) return &kv.second;
        return nullptr;
    }
    wstring s(const wchar_t* key, const wstring& def = L"") const {
        const Json* v = get(key);
        return (v && v->type == Str) ? v->str : def;
    }
    long long i(const wchar_t* key, long long def = 0) const {
        const Json* v = get(key);
        return (v && v->type == Num) ? (long long)llround(v->num) : def;
    }
    bool boolean(const wchar_t* key, bool def = false) const {
        const Json* v = get(key);
        if (!v) return def;
        if (v->type == Bool) return v->b;
        if (v->type == Num) return v->num != 0;
        return def;
    }
};
struct JsonParser {
    const char* p; const char* end;
    void ws() { while (p < end && (*p == ' ' || *p == '\n' || *p == '\r' || *p == '\t')) p++; }
    bool parse(Json& out) { ws(); return value(out); }
    bool value(Json& out) {
        ws(); if (p >= end) return false;
        char c = *p;
        if (c == '{') {
            p++; out.type = Json::Obj; ws();
            if (p < end && *p == '}') { p++; return true; }
            while (true) {
                ws(); wstring key;
                if (!parseString(key)) return false;
                ws(); if (p >= end || *p != ':') return false; p++;
                Json v; if (!value(v)) return false;
                out.obj.emplace_back(std::move(key), std::move(v));
                ws(); if (p < end && *p == ',') { p++; continue; }
                if (p < end && *p == '}') { p++; return true; }
                return false;
            }
        }
        if (c == '[') {
            p++; out.type = Json::Arr; ws();
            if (p < end && *p == ']') { p++; return true; }
            while (true) {
                Json v; if (!value(v)) return false;
                out.arr.push_back(std::move(v));
                ws(); if (p < end && *p == ',') { p++; continue; }
                if (p < end && *p == ']') { p++; return true; }
                return false;
            }
        }
        if (c == '"') { out.type = Json::Str; return parseString(out.str); }
        if (strncmp(p, "true", 4) == 0) { p += 4; out.type = Json::Bool; out.b = true; return true; }
        if (strncmp(p, "false", 5) == 0) { p += 5; out.type = Json::Bool; out.b = false; return true; }
        if (strncmp(p, "null", 4) == 0) { p += 4; out.type = Json::Null; return true; }
        char* e = nullptr;
        out.num = strtod(p, &e);
        if (e == p) return false;
        p = e; out.type = Json::Num; return true;
    }
    bool hex4(unsigned& cp) {
        if (end - p < 4) return false;
        cp = 0;
        for (int i = 0; i < 4; i++) {
            char c = *p++; cp <<= 4;
            if (c >= '0' && c <= '9') cp += c - '0';
            else if (c >= 'a' && c <= 'f') cp += c - 'a' + 10;
            else if (c >= 'A' && c <= 'F') cp += c - 'A' + 10;
            else return false;
        }
        return true;
    }
    bool parseString(wstring& out) {
        if (p >= end || *p != '"') return false;
        p++; out.clear();
        string chunk;
        auto flush = [&]() { if (!chunk.empty()) { out += utf8ToWide(chunk); chunk.clear(); } };
        while (p < end) {
            char c = *p++;
            if (c == '"') { flush(); return true; }
            if (c == '\\') {
                flush();
                if (p >= end) return false;
                char e = *p++;
                switch (e) {
                    case '"': out += L'"'; break;
                    case '\\': out += L'\\'; break;
                    case '/': out += L'/'; break;
                    case 'b': out += L'\b'; break;
                    case 'f': out += L'\f'; break;
                    case 'n': out += L'\n'; break;
                    case 'r': out += L'\r'; break;
                    case 't': out += L'\t'; break;
                    case 'u': {
                        unsigned cp; if (!hex4(cp)) return false;
                        if (cp >= 0xD800 && cp <= 0xDBFF && end - p >= 6 && p[0] == '\\' && p[1] == 'u') {
                            p += 2; unsigned lo; if (!hex4(lo)) return false;
                            cp = 0x10000 + ((cp - 0xD800) << 10) + (lo - 0xDC00);
                        }
                        if (cp < 0x10000) out += (wchar_t)cp;
                        else { cp -= 0x10000; out += (wchar_t)(0xD800 + (cp >> 10)); out += (wchar_t)(0xDC00 + (cp & 0x3FF)); }
                        break;
                    }
                    default: return false;
                }
            } else chunk += c;
        }
        return false;
    }
};
static bool parseJson(const string& body, Json& out) {
    JsonParser jp{ body.data(), body.data() + body.size() };
    return jp.parse(out);
}

// ------------------------------------------------------------------ HTTP (WinHTTP)
struct HttpResult {
    int status = 0;
    string body;
    wstring error;
};
static HttpResult httpRequest(const wchar_t* method, const wstring& path,
                              const string& bodyUtf8, const wstring& token,
                              const wchar_t* host = kApiHost) {
    HttpResult r;
    HINTERNET session = WinHttpOpen(L"A1DecorationAdmin/2.0 (Native Windows)",
        WINHTTP_ACCESS_TYPE_DEFAULT_PROXY, WINHTTP_NO_PROXY_NAME, WINHTTP_NO_PROXY_BYPASS, 0);
    if (!session) { r.error = L"Could not start the network connection."; return r; }
    WinHttpSetTimeouts(session, 15000, 15000, 20000, 30000);
    HINTERNET connect = WinHttpConnect(session, host, INTERNET_DEFAULT_HTTPS_PORT, 0);
    if (!connect) { r.error = L"Could not reach the store server. Check your internet connection."; WinHttpCloseHandle(session); return r; }
    HINTERNET req = WinHttpOpenRequest(connect, method, path.c_str(), nullptr,
        WINHTTP_NO_REFERER, WINHTTP_DEFAULT_ACCEPT_TYPES, WINHTTP_FLAG_SECURE);
    if (!req) { r.error = L"Could not create the request."; WinHttpCloseHandle(connect); WinHttpCloseHandle(session); return r; }
    wstring headers = L"Accept: application/json\r\n";
    if (!bodyUtf8.empty()) headers += L"Content-Type: application/json; charset=utf-8\r\n";
    if (!token.empty()) headers += L"Authorization: Bearer " + token + L"\r\n";
    BOOL ok = WinHttpSendRequest(req, headers.c_str(), (DWORD)headers.size(),
        bodyUtf8.empty() ? WINHTTP_NO_REQUEST_DATA : (LPVOID)bodyUtf8.data(),
        (DWORD)bodyUtf8.size(), (DWORD)bodyUtf8.size(), 0);
    if (ok) ok = WinHttpReceiveResponse(req, nullptr);
    if (!ok) {
        r.error = L"Network error. Check your internet connection and try again.";
    } else {
        DWORD status = 0, len = sizeof(status);
        WinHttpQueryHeaders(req, WINHTTP_QUERY_STATUS_CODE | WINHTTP_QUERY_FLAG_NUMBER,
            WINHTTP_HEADER_NAME_BY_INDEX, &status, &len, WINHTTP_NO_HEADER_INDEX);
        r.status = (int)status;
        DWORD avail = 0;
        while (WinHttpQueryDataAvailable(req, &avail) && avail > 0) {
            size_t old = r.body.size();
            r.body.resize(old + avail);
            DWORD read = 0;
            if (!WinHttpReadData(req, &r.body[old], avail, &read)) { r.body.resize(old); break; }
            r.body.resize(old + read);
            if (read == 0) break;
        }
    }
    WinHttpCloseHandle(req);
    WinHttpCloseHandle(connect);
    WinHttpCloseHandle(session);
    return r;
}
static wstring apiErrorMessage(const HttpResult& r, const wchar_t* fallback) {
    if (!r.error.empty()) return r.error;
    Json j;
    if (parseJson(r.body, j)) {
        wstring e = j.s(L"error");
        if (!e.empty()) return e;
    }
    return fallback;
}

// ------------------------------------------------------------------ app state
struct Product {
    long long id = 0, price = 0, mrp = 0, stock = 0;
    wstring name, category, sku, section, status, description, imageData;
};
struct Category { long long id = 0; wstring name; wstring section = L"product"; long long count = 0; };
struct Customer { wstring name, mobile, created; };
struct MonthUser { wstring username, accountType; long long logins = 0; };
struct MonthLogins { wstring month; long long total = 0; vector<MonthUser> users; };

static HWND g_main = nullptr;
static wstring g_token, g_userName, g_username, g_accountType;
static bool g_isDeveloper = false;
static vector<Product> g_products;
static vector<Category> g_categories;
static vector<Customer> g_customers;
static vector<MonthLogins> g_monthlyLogins;
static int g_monthlyPeriod = 0;
static int g_stockFilter = 0;
static int g_sortMode = 0; // 0 default 1 name 2 price low 3 price high 4 stock low
static bool g_showLoginPass = false;
static bool g_showSetPass = false;
static long long g_lowCount = 0, g_outCount = 0;
static bool g_passMsgOk = false;
static long long stTotal = 0, stActive = 0, stOut = 0, stDecoration = 0, stProductItems = 0, stCustomers = 0;
static bool g_hasStats = false;
static int g_tab = 0;              // 0 dashboard 1 products 2 folders 3 customers 4 settings
static bool g_loggedIn = false;
static bool g_busy = false;
static wstring g_categoryFilter;   // empty = all
static int g_sectionFilter = 0;    // 0 all 1 product 2 decoration
static vector<long long> g_visibleProductIds; // listview row -> product id
static double g_scale = 1.0;
static int S(int v) { return (int)lround(v * g_scale); }
static ULONG_PTR g_gdiplus = 0;
static Gdiplus::Bitmap* g_logoBmp = nullptr;

static wstring displayName() { return g_isDeveloper ? L"A1 Decoration" : (g_userName.empty() ? L"Admin" : g_userName); }
static wstring accountTypeText() { return g_isDeveloper ? L"Developer" : L"Owner"; }
static wstring accessText() { return g_isDeveloper ? L"Developer Access" : L"Owner Access"; }

// ------------------------------------------------------------------ registry + DPAPI
static const wchar_t* kRegKey = L"Software\\A1DecorationAdmin";
static void regSetDword(const wchar_t* name, DWORD v) {
    HKEY k; if (RegCreateKeyExW(HKEY_CURRENT_USER, kRegKey, 0, nullptr, 0, KEY_SET_VALUE, nullptr, &k, nullptr) == ERROR_SUCCESS) {
        RegSetValueExW(k, name, 0, REG_DWORD, (BYTE*)&v, sizeof(v)); RegCloseKey(k);
    }
}
static DWORD regGetDword(const wchar_t* name, DWORD def) {
    HKEY k; DWORD v = def, len = sizeof(v), type = 0;
    if (RegOpenKeyExW(HKEY_CURRENT_USER, kRegKey, 0, KEY_QUERY_VALUE, &k) == ERROR_SUCCESS) {
        if (RegQueryValueExW(k, name, nullptr, &type, (BYTE*)&v, &len) != ERROR_SUCCESS) v = def;
        RegCloseKey(k);
    }
    return v;
}
static void saveRemembered(const wstring& token, const wstring& username) {
    HKEY k;
    if (RegCreateKeyExW(HKEY_CURRENT_USER, kRegKey, 0, nullptr, 0, KEY_SET_VALUE, nullptr, &k, nullptr) != ERROR_SUCCESS) return;
    if (token.empty()) {
        RegDeleteValueW(k, L"Token");
        RegDeleteValueW(k, L"Username");
    } else {
        string t = wideToUtf8(token);
        DATA_BLOB in{ (DWORD)t.size(), (BYTE*)t.data() }, out{};
        if (CryptProtectData(&in, L"A1 Decoration Admin session", nullptr, nullptr, nullptr, 0, &out)) {
            RegSetValueExW(k, L"Token", 0, REG_BINARY, out.pbData, out.cbData);
            LocalFree(out.pbData);
        }
        RegSetValueExW(k, L"Username", 0, REG_SZ, (BYTE*)username.c_str(), (DWORD)((username.size() + 1) * sizeof(wchar_t)));
    }
    RegCloseKey(k);
}
static bool loadRemembered(wstring& token, wstring& username) {
    HKEY k;
    if (RegOpenKeyExW(HKEY_CURRENT_USER, kRegKey, 0, KEY_QUERY_VALUE, &k) != ERROR_SUCCESS) return false;
    BYTE buf[8192]; DWORD len = sizeof(buf), type = 0;
    bool ok = false;
    if (RegQueryValueExW(k, L"Token", nullptr, &type, buf, &len) == ERROR_SUCCESS && len > 0) {
        DATA_BLOB in{ len, buf }, out{};
        if (CryptUnprotectData(&in, nullptr, nullptr, nullptr, nullptr, 0, &out)) {
            token = utf8ToWide(string((char*)out.pbData, out.cbData));
            LocalFree(out.pbData);
            ok = !token.empty();
        }
    }
    wchar_t ubuf[256]; DWORD ulen = sizeof(ubuf);
    if (RegQueryValueExW(k, L"Username", nullptr, &type, (BYTE*)ubuf, &ulen) == ERROR_SUCCESS) username = ubuf;
    RegCloseKey(k);
    return ok;
}

// ------------------------------------------------------------------ base64 + images
static string base64Encode(const BYTE* data, size_t len) {
    static const char* t = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    string out; out.reserve((len + 2) / 3 * 4);
    for (size_t i = 0; i < len; i += 3) {
        unsigned v = data[i] << 16;
        if (i + 1 < len) v |= data[i + 1] << 8;
        if (i + 2 < len) v |= data[i + 2];
        out += t[(v >> 18) & 63]; out += t[(v >> 12) & 63];
        out += (i + 1 < len) ? t[(v >> 6) & 63] : '=';
        out += (i + 2 < len) ? t[v & 63] : '=';
    }
    return out;
}
static vector<BYTE> base64Decode(const string& s) {
    vector<BYTE> out;
    int val = 0, bits = -8;
    for (char c : s) {
        int d;
        if (c >= 'A' && c <= 'Z') d = c - 'A';
        else if (c >= 'a' && c <= 'z') d = c - 'a' + 26;
        else if (c >= '0' && c <= '9') d = c - '0' + 52;
        else if (c == '+') d = 62;
        else if (c == '/') d = 63;
        else if (c == '=') break;
        else continue;
        val = (val << 6) | d; bits += 6;
        if (bits >= 0) { out.push_back((BYTE)((val >> bits) & 0xFF)); bits -= 8; }
    }
    return out;
}
static Gdiplus::Bitmap* bitmapFromBytes(const BYTE* data, size_t len) {
    if (!data || len == 0) return nullptr;
    HGLOBAL mem = GlobalAlloc(GMEM_MOVEABLE, len);
    if (!mem) return nullptr;
    void* dst = GlobalLock(mem);
    memcpy(dst, data, len);
    GlobalUnlock(mem);
    IStream* stream = nullptr;
    if (CreateStreamOnHGlobal(mem, TRUE, &stream) != S_OK) { GlobalFree(mem); return nullptr; }
    Gdiplus::Bitmap* src = Gdiplus::Bitmap::FromStream(stream);
    Gdiplus::Bitmap* bmp = nullptr;
    if (src && src->GetLastStatus() == Gdiplus::Ok && src->GetWidth() > 0) {
        // Clone: GDI+ needs the source stream alive for the bitmap's lifetime,
        // so copy into an independent bitmap before releasing the stream.
        bmp = new Gdiplus::Bitmap(src->GetWidth(), src->GetHeight(), PixelFormat32bppARGB);
        Gdiplus::Graphics g(bmp);
        g.DrawImage(src, 0, 0, (int)src->GetWidth(), (int)src->GetHeight());
        if (bmp->GetLastStatus() != Gdiplus::Ok) { delete bmp; bmp = nullptr; }
    }
    delete src;
    stream->Release();
    return bmp;
}
static int getEncoderClsid(const wchar_t* mime, CLSID* clsid) {
    UINT count = 0, size = 0;
    Gdiplus::GetImageEncodersSize(&count, &size);
    if (!size) return -1;
    vector<BYTE> buf(size);
    auto* info = (Gdiplus::ImageCodecInfo*)buf.data();
    Gdiplus::GetImageEncoders(count, size, info);
    for (UINT i = 0; i < count; i++)
        if (wcscmp(info[i].MimeType, mime) == 0) { *clsid = info[i].Clsid; return (int)i; }
    return -1;
}
// Load a photo file, shrink to maxDim, JPEG-encode, return data URI ("" on failure).
static wstring photoFileToDataUri(const wstring& path) {
    std::unique_ptr<Gdiplus::Bitmap> src(Gdiplus::Bitmap::FromFile(path.c_str()));
    if (!src || src->GetLastStatus() != Gdiplus::Ok) return L"";
    CLSID jpeg; if (getEncoderClsid(L"image/jpeg", &jpeg) < 0) return L"";
    const struct { int dim; long quality; } tries[] = { {900, 82}, {700, 72}, {550, 62}, {420, 55} };
    for (auto t : tries) {
        int w = (int)src->GetWidth(), h = (int)src->GetHeight();
        double scale = std::min(1.0, (double)t.dim / std::max(w, h));
        int nw = std::max(1, (int)lround(w * scale)), nh = std::max(1, (int)lround(h * scale));
        Gdiplus::Bitmap small(nw, nh, PixelFormat24bppRGB);
        {
            Gdiplus::Graphics g(&small);
            g.SetInterpolationMode(Gdiplus::InterpolationModeHighQualityBicubic);
            g.Clear(Gdiplus::Color(255, 255, 255));
            g.DrawImage(src.get(), 0, 0, nw, nh);
        }
        IStream* stream = nullptr;
        if (CreateStreamOnHGlobal(nullptr, TRUE, &stream) != S_OK) return L"";
        Gdiplus::EncoderParameters params{};
        params.Count = 1;
        params.Parameter[0].Guid = Gdiplus::EncoderQuality;
        params.Parameter[0].Type = Gdiplus::EncoderParameterValueTypeLong;
        params.Parameter[0].NumberOfValues = 1;
        params.Parameter[0].Value = &t.quality;
        wstring uri;
        if (small.Save(stream, &jpeg, &params) == Gdiplus::Ok) {
            HGLOBAL mem = nullptr;
            if (GetHGlobalFromStream(stream, &mem) == S_OK && mem) {
                SIZE_T len = GlobalSize(mem);
                BYTE* data = (BYTE*)GlobalLock(mem);
                string b64 = base64Encode(data, len);
                GlobalUnlock(mem);
                uri = L"data:image/jpeg;base64," + utf8ToWide(b64);
            }
        }
        stream->Release();
        if (!uri.empty() && uri.size() <= 840000) return uri; // server limit is 850000
        if (uri.empty()) return L"";
    }
    return L"";
}

// ------------------------------------------------------------------ fonts
static HFONT fTitle = nullptr, fHeading = nullptr, fBody = nullptr, fBodyBold = nullptr,
             fSmall = nullptr, fSmallBold = nullptr, fStatNum = nullptr, fNav = nullptr,
             fHero = nullptr, fCardTitle = nullptr, fPrice = nullptr, fSub = nullptr;
static HFONT makeFontW(int pt, int weight) {
    int h = -MulDiv(pt, (int)lround(96 * g_scale), 72);
    return CreateFontW(h, 0, 0, 0, weight, FALSE, FALSE, FALSE,
        DEFAULT_CHARSET, OUT_DEFAULT_PRECIS, CLIP_DEFAULT_PRECIS, CLEARTYPE_QUALITY,
        DEFAULT_PITCH | FF_DONTCARE, L"Segoe UI");
}
static void rebuildFonts() {
    HFONT* all[] = { &fTitle, &fHeading, &fBody, &fBodyBold, &fSmall, &fSmallBold,
                     &fStatNum, &fNav, &fHero, &fCardTitle, &fPrice, &fSub };
    for (auto f : all) if (*f) { DeleteObject(*f); *f = nullptr; }
    fTitle = makeFontW(24, FW_BOLD);
    fHeading = makeFontW(20, FW_BOLD);
    fBody = makeFontW(11, FW_NORMAL);
    fBodyBold = makeFontW(11, FW_SEMIBOLD);
    fSmall = makeFontW(9, FW_NORMAL);
    fSmallBold = makeFontW(9, FW_BOLD);
    fStatNum = makeFontW(23, FW_BOLD);
    fNav = makeFontW(11, FW_SEMIBOLD);
    fHero = makeFontW(25, FW_BOLD);
    fCardTitle = makeFontW(13, FW_BOLD);
    fPrice = makeFontW(14, FW_BOLD);
    fSub = makeFontW(11, FW_NORMAL);
}

// ------------------------------------------------------------------ control ids
enum {
    ID_LOGIN_USER = 100, ID_LOGIN_PASS, ID_LOGIN_SHOW, ID_LOGIN_REMEMBER, ID_LOGIN_BTN,
    ID_LOGIN_ERROR, ID_LOGIN_CARD,
    ID_NAV_DASH, ID_NAV_PRODUCTS, ID_NAV_FOLDERS, ID_NAV_CUSTOMERS, ID_NAV_SETTINGS,
    ID_SIGNOUT, ID_REFRESH, ID_STATUS,
    ID_DASH_HEADING, ID_DASH_SUB, ID_DASH_WARN, ID_DASH_ADD, ID_DASH_RECENT_LABEL, ID_DASH_LIST,
    ID_DASH_LOW, ID_DASH_OUT,
    ID_STAT_0, ID_STAT_1, ID_STAT_2, ID_STAT_3, ID_STAT_4, ID_STAT_5,
    ID_PROD_HEADING, ID_PROD_SEARCH, ID_PROD_SECTION, ID_PROD_CATEGORY,
    ID_PROD_ADD, ID_PROD_EDIT, ID_PROD_DELETE, ID_PROD_LIST, ID_PROD_COUNT, ID_PROD_STOCK_CLEAR,
    ID_FOLDER_LIST, ID_FOLDER_HEADING, ID_FOLDER_SUB, ID_FOLDER_ADD, ID_FOLDER_DELETE,
    ID_CUST_LIST, ID_CUST_HEADING, ID_CUST_SUB, ID_CUST_WHATSAPP,
    ID_CUST_MONTH_CARD, ID_CUST_MONTH_TITLE, ID_CUST_MONTH_SUB,
    ID_CUST_MONTH_THIS, ID_CUST_MONTH_PREV, ID_CUST_MONTH_HEADING, ID_CUST_MONTH_DETAILS,
    ID_SET_HEADING, ID_SET_CARD, ID_SET_NAME, ID_SET_TYPE, ID_SET_DETAILS,
    ID_SET_DARK, ID_SET_STORE, ID_SET_REFRESH, ID_SET_SIGNOUT, ID_SET_VERSION,
    ID_SET_PASS_CARD, ID_SET_PASS_TITLE, ID_SET_PASS_SUB,
    ID_SET_PASS_LBL_CUR, ID_SET_PASS_CUR, ID_SET_PASS_LBL_NEW, ID_SET_PASS_NEW,
    ID_SET_PASS_LBL_CONFIRM, ID_SET_PASS_CONFIRM, ID_SET_PASS_MSG, ID_SET_PASS_BTN,
    ID_LOGIN_HERO = 220, ID_DASH_HERO, ID_DASH_SECTION_PRODUCTS, ID_DASH_SECTION_DECORATION,
    ID_PROD_SORT, ID_PROD_SUB, ID_SET_APP_CARD, ID_SET_PASS_EYE, ID_DASH_CHOOSE_LABEL,
    ID_FOLDER_CARD_HINT, ID_CUST_CARD_HINT
};
static LRESULT CALLBACK hoverSubProc(HWND, UINT, WPARAM, LPARAM, UINT_PTR, DWORD_PTR);
static LRESULT CALLBACK inputSubProc(HWND, UINT, WPARAM, LPARAM, UINT_PTR, DWORD_PTR);
static bool isHover(HWND h) { return h && GetPropW(h, L"A1Hover") != nullptr; }
static HWND ctl(int id) { return GetDlgItem(g_main, id); }
static void setText(int id, const wstring& t) { if (HWND h = ctl(id)) SetWindowTextW(h, t.c_str()); }
static wstring getText(HWND h) {
    int n = GetWindowTextLengthW(h);
    wstring s(n + 1, L'\0');
    GetWindowTextW(h, &s[0], n + 1);
    s.resize(n);
    return s;
}
static HWND mk(HWND parent, const wchar_t* cls, const wchar_t* text, DWORD style,
               int id, HFONT font) {
    HWND h = CreateWindowExW(0, cls, text, WS_CHILD | WS_CLIPSIBLINGS | style, 0, 0, 10, 10,
        parent, (HMENU)(INT_PTR)id, GetModuleHandleW(nullptr), nullptr);
    if (font) SendMessageW(h, WM_SETFONT, (WPARAM)font, TRUE);
    return h;
}
static HWND mkButton(HWND parent, const wchar_t* text, int id) {
    HWND h = mk(parent, L"BUTTON", text, BS_OWNERDRAW | WS_TABSTOP, id, fBodyBold);
    SetWindowSubclass(h, hoverSubProc, 1, 0);
    return h;
}
static HWND mkCombo(HWND parent, int id) {
    HWND h = mk(parent, L"COMBOBOX", L"",
        CBS_DROPDOWNLIST | WS_TABSTOP | WS_VSCROLL | CBS_HASSTRINGS, id, fBody);
    SendMessageW(h, CB_SETITEMHEIGHT, (WPARAM)-1, S(30));
    SendMessageW(h, CB_SETITEMHEIGHT, 0, S(28));
    SetWindowSubclass(h, inputSubProc, 2, 0);
    return h;
}
static HWND mkStatic(HWND parent, const wchar_t* text, int id, HFONT font, DWORD extra = 0) {
    return mk(parent, L"STATIC", text, SS_LEFT | extra, id, font);
}
static HWND mkEdit(HWND parent, int id, DWORD extra = 0) {
    HWND h = CreateWindowExW(WS_EX_CLIENTEDGE, L"EDIT", L"",
        WS_CHILD | WS_CLIPSIBLINGS | WS_TABSTOP | ES_AUTOHSCROLL | extra, 0, 0, 10, 10,
        parent, (HMENU)(INT_PTR)id, GetModuleHandleW(nullptr), nullptr);
    SendMessageW(h, WM_SETFONT, (WPARAM)fBody, TRUE);
    SendMessageW(h, EM_SETMARGINS, EC_LEFTMARGIN | EC_RIGHTMARGIN, MAKELONG(S(8), S(8)));
    SetWindowSubclass(h, inputSubProc, 2, 0);
    return h;
}
static vector<int> g_layoutVisible;
static bool isPanelId(int id) {
    return id == ID_LOGIN_CARD || id == ID_LOGIN_HERO || id == ID_DASH_HERO ||
           (id >= ID_STAT_0 && id <= ID_STAT_5) || id == ID_CUST_MONTH_CARD ||
           id == ID_SET_CARD || id == ID_SET_PASS_CARD || id == ID_SET_APP_CARD;
}
static void place(int id, int x, int y, int w, int h, bool show = true) {
    HWND c = ctl(id);
    if (!c) return;
    if (!show) { ShowWindow(c, SW_HIDE); return; }
    g_layoutVisible.push_back(id);
    // Decorative panels go to the BACK and are click-through (HTTRANSPARENT);
    // every real input/button is brought to the FRONT. This fixes the old
    // bug where the first-created panel covered buttons/checkboxes.
    // Panels to the back; inputs keep their natural (creation/tab) order.
    // HWND_TOP here reversed tab order and broke Wine X stacking.
    if (isPanelId(id))
        SetWindowPos(c, HWND_BOTTOM, S(x), S(y), S(w), S(h),
                     SWP_NOACTIVATE | SWP_SHOWWINDOW);
    else
        SetWindowPos(c, nullptr, S(x), S(y), S(w), S(h),
                     SWP_NOACTIVATE | SWP_SHOWWINDOW | SWP_NOZORDER);
}
static void showCtl(int id, bool show) { if (HWND c = ctl(id)) ShowWindow(c, show ? SW_SHOW : SW_HIDE); }

// ------------------------------------------------------------------ premium drawing helpers (GDI+)
enum IconId { IC_GRID, IC_BOX, IC_FOLDER, IC_USERS, IC_GEAR, IC_REFRESH, IC_EYE, IC_EYE_OFF,
              IC_PLUS, IC_PENCIL, IC_TRASH, IC_WARN, IC_CHECK, IC_STORE, IC_LOCK, IC_MOON,
              IC_PHONE, IC_LOGOUT, IC_HEART, IC_TAG, IC_LAYERS, IC_SEARCH };
static Gdiplus::Color gpCol(COLORREF c, BYTE a = 255) {
    return Gdiplus::Color(a, GetRValue(c), GetGValue(c), GetBValue(c));
}
static void roundPath(Gdiplus::GraphicsPath& path, Gdiplus::RectF r, float rad) {
    float d = rad * 2;
    if (d > r.Width) d = r.Width;
    if (d > r.Height) d = r.Height;
    path.AddArc(r.X, r.Y, d, d, 180, 90);
    path.AddArc(r.X + r.Width - d, r.Y, d, d, 270, 90);
    path.AddArc(r.X + r.Width - d, r.Y + r.Height - d, d, d, 0, 90);
    path.AddArc(r.X, r.Y + r.Height - d, d, d, 90, 90);
    path.CloseFigure();
}
static void fillRound(Gdiplus::Graphics& g, Gdiplus::RectF r, float rad, Gdiplus::Brush& br) {
    Gdiplus::GraphicsPath path; roundPath(path, r, rad); g.FillPath(&br, &path);
}
static void strokeRound(Gdiplus::Graphics& g, Gdiplus::RectF r, float rad, Gdiplus::Color col, float w = 1.0f) {
    Gdiplus::GraphicsPath path; roundPath(path, r, rad);
    Gdiplus::Pen pen(col, w); g.DrawPath(&pen, &path);
}
static void cardShadow(Gdiplus::Graphics& g, Gdiplus::RectF r, float rad) {
    for (int i = 3; i >= 1; i--) {
        Gdiplus::RectF sr(r.X + i, r.Y + i + 2, r.Width, r.Height);
        Gdiplus::SolidBrush br(Gdiplus::Color((BYTE)(10 + i * 4), 150, 30, 90));
        fillRound(g, sr, rad, br);
    }
}
static void gradFill(Gdiplus::Graphics& g, Gdiplus::RectF r, float rad,
                     COLORREF c1, COLORREF c2, float angle = 35.0f) {
    Gdiplus::LinearGradientBrush br(r, gpCol(c1), gpCol(c2), angle);
    fillRound(g, r, rad, br);
}
static void drawIcon(Gdiplus::Graphics& g, int icon, Gdiplus::RectF r, Gdiplus::Color col, float wdt = 2.0f) {
    g.SetSmoothingMode(Gdiplus::SmoothingModeAntiAlias);
    Gdiplus::Pen pen(col, wdt);
    pen.SetStartCap(Gdiplus::LineCapRound); pen.SetEndCap(Gdiplus::LineCapRound);
    pen.SetLineJoin(Gdiplus::LineJoinRound);
    float x = r.X, y = r.Y, w = r.Width, h = r.Height;
    auto L = [&](float x1, float y1, float x2, float y2) {
        g.DrawLine(&pen, x + x1 * w, y + y1 * h, x + x2 * w, y + y2 * h);
    };
    auto RR = [&](float rx, float ry, float rw, float rh, float rad) {
        Gdiplus::GraphicsPath pth;
        roundPath(pth, Gdiplus::RectF(x + rx * w, y + ry * h, rw * w, rh * h), rad);
        g.DrawPath(&pen, &pth);
    };
    auto EL = [&](float rx, float ry, float rw, float rh) {
        g.DrawEllipse(&pen, x + rx * w, y + ry * h, rw * w, rh * h);
    };
    switch (icon) {
        case IC_GRID:
            RR(0.05f,0.05f,0.40f,0.40f,3); RR(0.55f,0.05f,0.40f,0.40f,3);
            RR(0.05f,0.55f,0.40f,0.40f,3); RR(0.55f,0.55f,0.40f,0.40f,3); break;
        case IC_BOX:
            RR(0.08f,0.22f,0.84f,0.68f,3); L(0.08f,0.42f,0.92f,0.42f); L(0.38f,0.42f,0.38f,0.58f); L(0.62f,0.42f,0.62f,0.58f); break;
        case IC_FOLDER: {
            Gdiplus::GraphicsPath pth;
            pth.AddLine(x+0.05f*w,y+0.85f*h,x+0.05f*w,y+0.22f*h);
            pth.AddLine(x+0.05f*w,y+0.22f*h,x+0.38f*w,y+0.22f*h);
            pth.AddLine(x+0.38f*w,y+0.22f*h,x+0.48f*w,y+0.36f*h);
            pth.AddLine(x+0.48f*w,y+0.36f*h,x+0.95f*w,y+0.36f*h);
            pth.AddLine(x+0.95f*w,y+0.36f*h,x+0.95f*w,y+0.85f*h);
            pth.CloseFigure(); g.DrawPath(&pen,&pth); break; }
        case IC_USERS:
            EL(0.18f,0.10f,0.36f,0.36f);
            g.DrawArc(&pen, x+0.05f*w, y+0.52f*h, 0.62f*w, 0.55f*h, 180, 180);
            EL(0.60f,0.18f,0.30f,0.30f);
            g.DrawArc(&pen, x+0.55f*w, y+0.56f*h, 0.45f*w, 0.45f*h, 180, 140); break;
        case IC_GEAR: {
            EL(0.32f,0.32f,0.36f,0.36f);
            for (int i = 0; i < 8; i++) {
                double a = i * 3.14159265 / 4;
                L(0.5f + 0.34f*(float)cos(a), 0.5f + 0.34f*(float)sin(a),
                  0.5f + 0.47f*(float)cos(a), 0.5f + 0.47f*(float)sin(a));
            } break; }
        case IC_REFRESH:
            g.DrawArc(&pen, x+0.12f*w, y+0.12f*h, 0.76f*w, 0.76f*h, -40, 290);
            L(0.88f,0.08f,0.90f,0.34f); L(0.88f,0.08f,0.64f,0.14f); break;
        case IC_EYE: case IC_EYE_OFF:
            g.DrawArc(&pen, x+0.02f*w, y+0.18f*h, 0.96f*w, 0.64f*h, 15, 150);
            g.DrawArc(&pen, x+0.02f*w, y+0.18f*h, 0.96f*w, 0.64f*h, 195, 150);
            EL(0.36f,0.33f,0.28f,0.34f);
            if (icon == IC_EYE_OFF) L(0.10f,0.90f,0.90f,0.10f);
            break;
        case IC_PLUS: L(0.5f,0.12f,0.5f,0.88f); L(0.12f,0.5f,0.88f,0.5f); break;
        case IC_PENCIL:
            L(0.14f,0.86f,0.20f,0.66f); L(0.20f,0.66f,0.68f,0.18f); L(0.68f,0.18f,0.82f,0.32f);
            L(0.82f,0.32f,0.34f,0.80f); L(0.34f,0.80f,0.14f,0.86f); L(0.60f,0.26f,0.74f,0.40f); break;
        case IC_TRASH:
            L(0.12f,0.24f,0.88f,0.24f); L(0.38f,0.24f,0.38f,0.10f); L(0.62f,0.10f,0.62f,0.24f);
            L(0.20f,0.24f,0.26f,0.90f); L(0.80f,0.24f,0.74f,0.90f); L(0.26f,0.90f,0.74f,0.90f);
            L(0.42f,0.40f,0.44f,0.74f); L(0.58f,0.40f,0.56f,0.74f); break;
        case IC_WARN:
            L(0.5f,0.08f,0.94f,0.88f); L(0.94f,0.88f,0.06f,0.88f); L(0.06f,0.88f,0.5f,0.08f);
            L(0.5f,0.38f,0.5f,0.64f); L(0.5f,0.74f,0.5f,0.78f); break;
        case IC_CHECK: L(0.14f,0.54f,0.40f,0.80f); L(0.40f,0.80f,0.88f,0.20f); break;
        case IC_STORE:
            L(0.14f,0.38f,0.20f,0.14f); L(0.20f,0.14f,0.80f,0.14f); L(0.80f,0.14f,0.86f,0.38f);
            g.DrawArc(&pen, x+0.10f*w, y+0.30f*h, 0.26f*w, 0.22f*h, 0, 180);
            g.DrawArc(&pen, x+0.37f*w, y+0.30f*h, 0.26f*w, 0.22f*h, 0, 180);
            g.DrawArc(&pen, x+0.64f*w, y+0.30f*h, 0.26f*w, 0.22f*h, 0, 180);
            L(0.16f,0.48f,0.16f,0.90f); L(0.84f,0.48f,0.84f,0.90f); L(0.16f,0.90f,0.84f,0.90f);
            RR(0.40f,0.62f,0.20f,0.28f,2); break;
        case IC_LOCK:
            RR(0.16f,0.44f,0.68f,0.46f,4);
            g.DrawArc(&pen, x+0.28f*w, y+0.10f*h, 0.44f*w, 0.55f*h, 180, 180);
            EL(0.44f,0.58f,0.12f,0.14f); break;
        case IC_MOON:
            g.DrawArc(&pen, x+0.14f*w, y+0.08f*h, 0.72f*w, 0.84f*h, 60, 240);
            g.DrawArc(&pen, x+0.36f*w, y+0.02f*h, 0.62f*w, 0.80f*h, 95, 190); break;
        case IC_PHONE:
            RR(0.28f,0.05f,0.44f,0.90f,5); L(0.44f,0.86f,0.56f,0.86f); break;
        case IC_LOGOUT:
            L(0.62f,0.14f,0.88f,0.14f); L(0.88f,0.14f,0.88f,0.86f); L(0.88f,0.86f,0.62f,0.86f);
            L(0.12f,0.5f,0.68f,0.5f); L(0.50f,0.30f,0.70f,0.5f); L(0.50f,0.70f,0.70f,0.5f); break;
        case IC_HEART: {
            Gdiplus::GraphicsPath pth;
            pth.AddBezier(x+0.5f*w,y+0.88f*h, x+0.05f*w,y+0.55f*h, x+0.08f*w,y+0.12f*h, x+0.32f*w,y+0.14f*h);
            pth.AddBezier(x+0.32f*w,y+0.14f*h, x+0.44f*w,y+0.15f*h, x+0.5f*w,y+0.26f*h, x+0.5f*w,y+0.34f*h);
            pth.AddBezier(x+0.5f*w,y+0.34f*h, x+0.5f*w,y+0.26f*h, x+0.56f*w,y+0.15f*h, x+0.68f*w,y+0.14f*h);
            pth.AddBezier(x+0.68f*w,y+0.14f*h, x+0.92f*w,y+0.12f*h, x+0.95f*w,y+0.55f*h, x+0.5f*w,y+0.88f*h);
            g.DrawPath(&pen,&pth); break; }
        case IC_TAG:
            L(0.12f,0.12f,0.55f,0.12f); L(0.55f,0.12f,0.90f,0.47f); L(0.90f,0.47f,0.47f,0.90f);
            L(0.47f,0.90f,0.12f,0.55f); L(0.12f,0.55f,0.12f,0.12f); EL(0.22f,0.22f,0.12f,0.12f); break;
        case IC_LAYERS:
            L(0.5f,0.08f,0.94f,0.32f); L(0.94f,0.32f,0.5f,0.56f); L(0.5f,0.56f,0.06f,0.32f); L(0.06f,0.32f,0.5f,0.08f);
            L(0.08f,0.58f,0.5f,0.82f); L(0.5f,0.82f,0.92f,0.58f); break;
        case IC_SEARCH:
            EL(0.08f,0.08f,0.62f,0.62f); L(0.62f,0.62f,0.92f,0.92f); break;
    }
}
// Text is drawn with GDI DrawText (not GDI+ DrawString): GDI+ text rendered
// blank under Wine and is font-substitution sensitive, while GDI text with
// Segoe UI is reliable on Windows and in Wine alike.
static HFONT gpFont(float pt, bool bold) {
    static std::map<int, HFONT> cache;
    int key = (int)lround(pt * 10) * 2 + (bold ? 1 : 0) + (int)lround(g_scale * 100) * 10000;
    auto it = cache.find(key);
    if (it != cache.end()) return it->second;
    int h = -std::max(8, (int)lround(pt * g_scale * 1.28f));
    HFONT f = CreateFontW(h, 0, 0, 0, bold ? FW_BOLD : FW_NORMAL, FALSE, FALSE, FALSE,
        DEFAULT_CHARSET, OUT_DEFAULT_PRECIS, CLIP_DEFAULT_PRECIS, CLEARTYPE_QUALITY,
        DEFAULT_PITCH | FF_DONTCARE, L"Segoe UI");
    cache[key] = f;
    return f;
}
static void gpText(Gdiplus::Graphics& g, const wstring& text, float pt, bool bold,
                   Gdiplus::RectF r, Gdiplus::Color col,
                   Gdiplus::StringAlignment ha = Gdiplus::StringAlignmentNear,
                   Gdiplus::StringAlignment va = Gdiplus::StringAlignmentCenter,
                   bool wrap = false, bool ellipsis = true) {
    if (text.empty()) return;
    HDC dc = g.GetHDC();
    SetBkMode(dc, TRANSPARENT);
    SetTextColor(dc, RGB(col.GetR(), col.GetG(), col.GetB()));
    HGDIOBJ old = SelectObject(dc, gpFont(pt, bold));
    RECT tr{ (LONG)lround(r.X), (LONG)lround(r.Y),
             (LONG)lround(r.X + r.Width), (LONG)lround(r.Y + r.Height) };
    UINT flags = DT_NOPREFIX;
    flags |= ha == Gdiplus::StringAlignmentCenter ? DT_CENTER
           : ha == Gdiplus::StringAlignmentFar ? DT_RIGHT : DT_LEFT;
    if (wrap) {
        flags |= DT_WORDBREAK;
        if (va == Gdiplus::StringAlignmentCenter) {
            RECT calc = tr;
            DrawTextW(dc, text.c_str(), -1, &calc, flags | DT_CALCRECT);
            int th = calc.bottom - calc.top;
            if (th < tr.bottom - tr.top) {
                int off = ((tr.bottom - tr.top) - th) / 2;
                tr.top += off;
            }
        }
    } else {
        flags |= DT_SINGLELINE;
        if (va == Gdiplus::StringAlignmentCenter) flags |= DT_VCENTER;
        else if (va == Gdiplus::StringAlignmentFar) flags |= DT_BOTTOM;
        if (ellipsis) flags |= DT_END_ELLIPSIS;
    }
    DrawTextW(dc, text.c_str(), -1, &tr, flags);
    SelectObject(dc, old);
    g.ReleaseHDC(dc);
}
static float gpMeasure(Gdiplus::Graphics& g, const wstring& text, float pt, bool bold) {
    HDC dc = g.GetHDC();
    HGDIOBJ old = SelectObject(dc, gpFont(pt, bold));
    SIZE sz{};
    GetTextExtentPoint32W(dc, text.c_str(), (int)text.size(), &sz);
    SelectObject(dc, old);
    g.ReleaseHDC(dc);
    return (float)sz.cx;
}
static void drawPill(Gdiplus::Graphics& g, Gdiplus::RectF r, COLORREF fill, const wstring& text,
                     COLORREF textCol, float pt = 11.0f) {
    Gdiplus::SolidBrush br(gpCol(fill));
    fillRound(g, r, r.Height / 2, br);
    gpText(g, text, pt, true, r, gpCol(textCol), Gdiplus::StringAlignmentCenter);
}

// hover / input subclasses: hover state, hand cursor, focus ring repaint
static LRESULT CALLBACK hoverSubProc(HWND hwnd, UINT msg, WPARAM wp, LPARAM lp,
                                    UINT_PTR, DWORD_PTR) {
    if (msg == WM_MOUSEMOVE && !isHover(hwnd)) {
        SetPropW(hwnd, L"A1Hover", (HANDLE)1);
        TRACKMOUSEEVENT tme{ sizeof(tme), TME_LEAVE, hwnd, 0 };
        TrackMouseEvent(&tme);
        InvalidateRect(hwnd, nullptr, FALSE);
    } else if (msg == WM_MOUSELEAVE) {
        RemovePropW(hwnd, L"A1Hover");
        InvalidateRect(hwnd, nullptr, FALSE);
    } else if (msg == WM_SETCURSOR) {
        SetCursor(LoadCursorW(nullptr, IDC_HAND));
        return TRUE;
    } else if (msg == WM_SETFOCUS || msg == WM_KILLFOCUS) {
        InvalidateRect(hwnd, nullptr, FALSE);
    } else if (msg == WM_NCDESTROY) {
        RemovePropW(hwnd, L"A1Hover");
        RemoveWindowSubclass(hwnd, hoverSubProc, 1);
    }
    return DefSubclassProc(hwnd, msg, wp, lp);
}
static LRESULT CALLBACK inputSubProc(HWND hwnd, UINT msg, WPARAM wp, LPARAM lp,
                                    UINT_PTR, DWORD_PTR) {
    if (msg == WM_SETFOCUS || msg == WM_KILLFOCUS) {
        if (HWND parent = GetParent(hwnd)) InvalidateRect(parent, nullptr, FALSE);
    } else if (msg == WM_NCDESTROY) {
        RemoveWindowSubclass(hwnd, inputSubProc, 2);
    }
    return DefSubclassProc(hwnd, msg, wp, lp);
}

// ------------------------------------------------------------------ panel (decorative, click-through)
enum PanelKind { PK_CARD, PK_STAT, PK_HERO, PK_LOGIN_HERO, PK_LOGIN_CARD };
struct PanelData {
    int kind = PK_CARD;
    wstring value, label, sub;
    int icon = IC_BOX;
    COLORREF accent = RGB(244,51,151);
};
static void paintPanel(HWND hwnd, HDC dc) {
    PanelData* d = (PanelData*)GetWindowLongPtrW(hwnd, GWLP_USERDATA);
    RECT rc; GetClientRect(hwnd, &rc);
    int W = rc.right, H = rc.bottom;
    // double buffer
    HDC mem = CreateCompatibleDC(dc);
    HBITMAP bmp = CreateCompatibleBitmap(dc, std::max(1, W), std::max(1, H));
    HGDIOBJ oldBmp = SelectObject(mem, bmp);
    FillRect(mem, &rc, g_brBg);
    {
        Gdiplus::Graphics g(mem);
        g.SetSmoothingMode(Gdiplus::SmoothingModeAntiAlias);
        g.SetInterpolationMode(Gdiplus::InterpolationModeHighQualityBicubic);
        g.SetTextRenderingHint(Gdiplus::TextRenderingHintClearTypeGridFit);
        float pad = (float)S(2);
        Gdiplus::RectF r(pad, pad, W - pad * 2, H - pad * 2);
        int kind = d ? d->kind : PK_CARD;
        if (kind == PK_HERO || kind == PK_LOGIN_HERO) {
            cardShadow(g, r, (float)S(24));
            gradFill(g, r, (float)S(24), P().sidebarTop, P().sidebarBottom, 30.0f);
            // decorative soft circles
            Gdiplus::SolidBrush c1(Gdiplus::Color(46, 255, 255, 255));
            Gdiplus::SolidBrush c2(Gdiplus::Color(30, 255, 255, 255));
            g.FillEllipse(&c1, r.X + r.Width - S(190), r.Y - S(90), (float)S(240), (float)S(240));
            g.FillEllipse(&c2, r.X + r.Width - S(90), r.Y + r.Height - S(70), (float)S(150), (float)S(150));
            g.FillEllipse(&c2, r.X - S(50), r.Y + r.Height - S(60), (float)S(130), (float)S(130));
            if (kind == PK_HERO) {
                float tx = r.X + S(26);
                gpText(g, d->value.empty() ? L"Store Dashboard" : d->value, 25, true,
                       Gdiplus::RectF(tx, r.Y + S(14), r.Width - S(360), (float)S(40)),
                       Gdiplus::Color(255,255,255,255));
                gpText(g, d->label, 12.5f, false,
                       Gdiplus::RectF(tx, r.Y + S(56), r.Width - S(360), (float)S(26)),
                       Gdiplus::Color(235,255,255,255));
                if (!d->sub.empty())
                    drawPill(g, Gdiplus::RectF(tx, r.Y + r.Height - S(36), (float)S(230), (float)S(24)),
                             RGB(255,255,255), d->sub, P().primaryDark, 11);
                if (g_logoBmp) {
                    float sz = (float)S(84);
                    Gdiplus::RectF lr(r.X + r.Width - S(330), r.Y + (r.Height - sz) / 2, sz, sz);
                    Gdiplus::SolidBrush wb(Gdiplus::Color(255,255,255,255));
                    fillRound(g, lr, (float)S(22), wb);
                    g.DrawImage(g_logoBmp, lr.X + S(6), lr.Y + S(6), sz - S(12), sz - S(12));
                }
            } else {
                // login hero: panda, brand, tagline, feature bullets
                float cx = r.X + r.Width / 2;
                if (g_logoBmp) {
                    float sz = (float)S(150);
                    Gdiplus::RectF lr(cx - sz / 2, r.Y + S(34), sz, sz);
                    Gdiplus::SolidBrush wb(Gdiplus::Color(255,255,255,255));
                    fillRound(g, lr, (float)S(36), wb);
                    g.DrawImage(g_logoBmp, lr.X + S(10), lr.Y + S(10), sz - S(20), sz - S(20));
                }
                gpText(g, L"A1 Decoration", 27, true,
                       Gdiplus::RectF(r.X + S(20), r.Y + S(200), r.Width - S(40), (float)S(42)),
                       Gdiplus::Color(255,255,255,255), Gdiplus::StringAlignmentCenter);
                gpText(g, L"A-One Gifts & Decor  \u00B7  Khatima", 12.5f, false,
                       Gdiplus::RectF(r.X + S(20), r.Y + S(244), r.Width - S(40), (float)S(24)),
                       Gdiplus::Color(235,255,255,255), Gdiplus::StringAlignmentCenter);
                const wchar_t* feats[] = { L"Products & Decoration catalogue",
                                           L"Folders, stock & Order ID control",
                                           L"Customers and monthly logins" };
                for (int i = 0; i < 3; i++) {
                    float fy = r.Y + S(300) + i * S(40);
                    Gdiplus::RectF chip(r.X + S(34), fy, r.Width - S(68), (float)S(32));
                    Gdiplus::SolidBrush cb(Gdiplus::Color(52, 255, 255, 255));
                    fillRound(g, chip, (float)S(16), cb);
                    drawIcon(g, IC_CHECK, Gdiplus::RectF(chip.X + S(14), fy + S(8), (float)S(16), (float)S(16)),
                             Gdiplus::Color(255,255,255,255), 2.4f);
                    gpText(g, feats[i], 12, true,
                           Gdiplus::RectF(chip.X + S(40), fy, chip.Width - S(48), (float)S(32)),
                           Gdiplus::Color(255,255,255,255));
                }
                gpText(g, L"a1decor.pages.dev", 11.5f, true,
                       Gdiplus::RectF(r.X + S(20), r.Y + r.Height - S(42), r.Width - S(40), (float)S(22)),
                       Gdiplus::Color(220,255,255,255), Gdiplus::StringAlignmentCenter);
            }
        } else {
            cardShadow(g, r, (float)S(20));
            Gdiplus::SolidBrush cb(gpCol(P().card));
            fillRound(g, r, (float)S(20), cb);
            strokeRound(g, r, (float)S(20), gpCol(P().border), 1.2f);
            if (kind == PK_STAT && d) {
                float isz = (float)S(44);
                Gdiplus::RectF ir(r.X + S(16), r.Y + S(14), isz, isz);
                Gdiplus::SolidBrush ib(gpCol(lerpColor(d->accent, RGB(255,255,255), g_dark ? 0.75 : 0.86)));
                fillRound(g, ir, (float)S(14), ib);
                drawIcon(g, d->icon, Gdiplus::RectF(ir.X + S(10), ir.Y + S(10), isz - S(20), isz - S(20)),
                         gpCol(g_dark ? lerpColor(d->accent, RGB(255,255,255), 0.35) : d->accent), 2.2f);
                gpText(g, d->value, 24, true,
                       Gdiplus::RectF(r.X + S(72), r.Y + S(10), r.Width - S(84), (float)S(40)),
                       gpCol(P().text));
                gpText(g, d->label, 11.5f, true,
                       Gdiplus::RectF(r.X + S(17), r.Y + r.Height - S(34), r.Width - S(30), (float)S(24)),
                       gpCol(P().muted));
            }
        }
    }
    BitBlt(dc, 0, 0, W, H, mem, 0, 0, SRCCOPY);
    SelectObject(mem, oldBmp);
    DeleteObject(bmp);
    DeleteDC(mem);
}
static LRESULT CALLBACK panelProc(HWND hwnd, UINT msg, WPARAM wp, LPARAM lp) {
    PanelData* d = (PanelData*)GetWindowLongPtrW(hwnd, GWLP_USERDATA);
    if (msg == WM_NCCREATE) {
        SetWindowLongPtrW(hwnd, GWLP_USERDATA, (LONG_PTR)new PanelData());
        return DefWindowProcW(hwnd, msg, wp, lp);
    }
    if (msg == WM_NCHITTEST) return HTTRANSPARENT; // decorative: never block inputs
    if (msg == WM_ERASEBKGND) return 1;
    if (msg == WM_DESTROY) { delete d; return 0; }
    if (msg == WM_PAINT) {
        PAINTSTRUCT ps; HDC dc = BeginPaint(hwnd, &ps);
        paintPanel(hwnd, dc);
        EndPaint(hwnd, &ps);
        return 0;
    }
    return DefWindowProcW(hwnd, msg, wp, lp);
}
static PanelData* panelData(int id) {
    HWND h = ctl(id);
    return h ? (PanelData*)GetWindowLongPtrW(h, GWLP_USERDATA) : nullptr;
}
static void setStat(int id, const wstring& label, long long value, int icon, COLORREF accent) {
    PanelData* d = panelData(id);
    if (d) { d->kind = PK_STAT; d->label = label; d->value = std::to_wstring(value);
             d->icon = icon; d->accent = accent; }
    if (HWND h = ctl(id)) InvalidateRect(h, nullptr, FALSE);
}

// ------------------------------------------------------------------ async jobs
#define WM_JOB_DONE (WM_APP + 1)
enum JobKind { JOB_LOGIN, JOB_REFRESH, JOB_SAVE, JOB_DELETE, JOB_FOLDER_DELETE, JOB_CHANGE_PASSWORD };
struct Job {
    JobKind kind;
    // inputs
    wstring identifier, password;
    bool remember = false;
    long long productId = 0;
    long long folderId = 0;
    wstring folderName;
    string bodyUtf8;
    wstring productName;
    // outputs
    HttpResult res;                 // login / save / delete
    HttpResult stats, products, categories, customers, monthly; // refresh
};
static void setBusy(bool busy, const wstring& status = L"") {
    g_busy = busy;
    setText(ID_STATUS, status);
    int ids[] = { ID_LOGIN_BTN, ID_REFRESH, ID_PROD_ADD, ID_DASH_ADD, ID_SET_REFRESH,
                  ID_FOLDER_ADD, ID_SET_PASS_BTN, ID_DASH_SECTION_PRODUCTS,
                  ID_DASH_SECTION_DECORATION, ID_DASH_LOW, ID_DASH_OUT };
    for (int id : ids) if (HWND h = ctl(id)) EnableWindow(h, !busy);
    SetCursor(LoadCursorW(nullptr, busy ? IDC_WAIT : IDC_ARROW));
}
static DWORD WINAPI jobThread(LPVOID param) {
    Job* job = (Job*)param;
    if (job->kind == JOB_LOGIN) {
        wstring body = L"{\"identifier\":\"" + jsonEscape(job->identifier) +
                       L"\",\"password\":\"" + jsonEscape(job->password) + L"\"}";
        job->res = httpRequest(L"POST", L"/api/auth/login", wideToUtf8(body), L"");
    } else if (job->kind == JOB_REFRESH) {
        job->stats = httpRequest(L"GET", L"/api/admin/stats", "", g_token);
        job->products = httpRequest(L"GET", L"/api/admin/products", "", g_token);
        job->categories = httpRequest(L"GET", L"/api/admin/folders", "", g_token);
        job->customers = httpRequest(L"GET", L"/api/admin/customers", "", g_token);
        job->monthly = httpRequest(L"GET", L"/api/admin/login-events/monthly", "", g_token);
    } else if (job->kind == JOB_SAVE) {
        if (job->productId > 0)
            job->res = httpRequest(L"PUT", L"/api/admin/products/" + std::to_wstring(job->productId), job->bodyUtf8, g_token);
        else
            job->res = httpRequest(L"POST", L"/api/admin/products", job->bodyUtf8, g_token);
    } else if (job->kind == JOB_DELETE) {
        job->res = httpRequest(L"DELETE", L"/api/admin/products/" + std::to_wstring(job->productId), "", g_token);
    } else if (job->kind == JOB_CHANGE_PASSWORD) {
        job->res = httpRequest(L"POST", L"/api/auth/change-password", job->bodyUtf8, g_token);
    } else if (job->kind == JOB_FOLDER_DELETE) {
        job->res = httpRequest(L"DELETE", L"/api/admin/folders/" + std::to_wstring(job->folderId), "", g_token);
    }
    PostMessageW(g_main, WM_JOB_DONE, 0, (LPARAM)job);
    return 0;
}
static void startJob(Job* job) {
    HANDLE t = CreateThread(nullptr, 0, jobThread, job, 0, nullptr);
    if (t) CloseHandle(t);
    else { job->res.error = L"Could not start the request."; PostMessageW(g_main, WM_JOB_DONE, 0, (LPARAM)job); }
}
static void applyTab();
static void refreshAll(const wchar_t* status = L"Loading store data...") {
#ifdef A1_DEMO_MODE
    (void)status;
    if (g_loggedIn) { setText(ID_STATUS, L"Demo data (test build)"); applyTab(); }
    return;
#endif
    if (!g_loggedIn || g_busy) return;
    setBusy(true, status);
    Job* job = new Job(); job->kind = JOB_REFRESH;
    startJob(job);
}

// forward declarations
static void layout();
static void applyTab();
static void fillProducts();
static void fillDashboard();
static void fillFolders();
static void fillCustomers();
static void fillSettings();
static void showLogin(const wstring& error = L"");
static void showMain();
static void sessionExpired();
#ifdef A1_DEMO_MODE
static void loadDemoData();
#endif
static void gridSetIds(int controlId, int mode, const vector<long long>& ids);
static int gridSelectedIndex(int controlId);
static long long gridSelectedId(int controlId);
static Product productFromJson(const Json& j) {
    Product p;
    p.id = j.i(L"id"); p.name = j.s(L"name"); p.category = j.s(L"category");
    p.sku = j.s(L"sku"); p.section = j.s(L"section", L"product");
    p.price = j.i(L"price"); p.mrp = j.i(L"mrp"); p.stock = j.i(L"stock");
    p.status = j.s(L"status", L"active"); p.description = j.s(L"description");
    p.imageData = j.s(L"image_data");
    return p;
}
static void applyUser(const Json& u) {
    if (!u.s(L"name").empty()) g_userName = u.s(L"name");
    if (!u.s(L"username").empty()) g_username = u.s(L"username");
    if (!u.s(L"account_type").empty()) g_accountType = u.s(L"account_type");
    if (u.get(L"is_developer")) g_isDeveloper = u.boolean(L"is_developer");
    wstring un = lowerW(g_username), at = lowerW(g_accountType);
    if (un == L"thedevofweb" || at.find(L"developer") != wstring::npos) g_isDeveloper = true;
    else if (un == L"owner" || at.find(L"owner") != wstring::npos) g_isDeveloper = false;
}
static void handleJobDone(Job* job) {
    std::unique_ptr<Job> guard(job);
    if (job->kind == JOB_LOGIN) {
        setBusy(false);
        Json j;
        if (job->res.status == 200 && parseJson(job->res.body, j) && j.boolean(L"ok")) {
            const Json* u = j.get(L"user");
            if (!u || u->s(L"role") != L"admin") {
                setText(ID_LOGIN_ERROR, L"This account is not an admin account.");
                return;
            }
            g_token = j.s(L"token");
            applyUser(*u);
            saveRemembered(job->remember ? g_token : L"", job->remember ? job->identifier : L"");
            setText(ID_LOGIN_ERROR, L"");
            SetWindowTextW(ctl(ID_LOGIN_PASS), L"");
            showMain();
            refreshAll();
        } else {
            setText(ID_LOGIN_ERROR, apiErrorMessage(job->res, L"Sign in failed. Please try again."));
        }
        return;
    }
    if (job->kind == JOB_REFRESH) {
        setBusy(false);
        if (job->stats.status == 401 || job->products.status == 401) { sessionExpired(); return; }
        bool anyOk = false;
        Json j;
        if (job->stats.status == 200 && parseJson(job->stats.body, j)) {
            const Json* st = j.get(L"stats");
            if (st) {
                stTotal = st->i(L"total_products"); stActive = st->i(L"active_products");
                stOut = st->i(L"out_of_stock"); stDecoration = st->i(L"decoration_products");
                stProductItems = st->i(L"product_items"); stCustomers = st->i(L"customers");
                g_hasStats = true; anyOk = true;
            }
            if (const Json* admin = j.get(L"admin")) applyUser(*admin);
        }
        if (job->products.status == 200 && parseJson(job->products.body, j)) {
            g_products.clear();
            if (const Json* arr = j.get(L"products"); arr && arr->type == Json::Arr)
                for (auto& item : arr->arr) g_products.push_back(productFromJson(item));
            anyOk = true;
        }
        if (job->categories.status == 200 && parseJson(job->categories.body, j)) {
            g_categories.clear();
            const Json* arr = j.get(L"folders");
            if (!arr) arr = j.get(L"categories");
            if (arr && arr->type == Json::Arr)
                for (auto& item : arr->arr) {
                    Category c;
                    c.id = item.i(L"id");
                    c.name = item.s(L"name");
                    c.section = item.s(L"section", L"product") == L"decoration" ? L"decoration" : L"product";
                    c.count = item.i(L"total_count", -1);
                    if (c.count < 0) c.count = item.i(L"product_count");
                    g_categories.push_back(c);
                }
            anyOk = true;
        }
        if (job->customers.status == 200 && parseJson(job->customers.body, j)) {
            g_customers.clear();
            if (const Json* arr = j.get(L"customers"); arr && arr->type == Json::Arr)
                for (auto& item : arr->arr)
                    g_customers.push_back({ item.s(L"name"), item.s(L"mobile"), item.s(L"created_at") });
            anyOk = true;
        }
        g_monthlyLogins.clear();
        if (job->monthly.status == 200 && parseJson(job->monthly.body, j)) {
            if (const Json* arr = j.get(L"months"); arr && arr->type == Json::Arr)
                for (auto& item : arr->arr) {
                    MonthLogins m;
                    m.month = item.s(L"month");
                    m.total = item.i(L"total");
                    if (const Json* users = item.get(L"users"); users && users->type == Json::Arr)
                        for (auto& u : users->arr)
                            m.users.push_back({ u.s(L"username"), u.s(L"account_type"), u.i(L"logins") });
                    if (!m.month.empty()) g_monthlyLogins.push_back(m);
                }
        }
        if (!anyOk) {
            setText(ID_STATUS, apiErrorMessage(job->stats, L"Could not load store data."));
        } else {
            SYSTEMTIME now; GetLocalTime(&now);
            wchar_t buf[64];
            swprintf(buf, 64, L"Updated %02d:%02d", now.wHour, now.wMinute);
            setText(ID_STATUS, buf);
        }
        // refresh category combo, keeping selection
        HWND combo = ctl(ID_PROD_CATEGORY);
        SendMessageW(combo, CB_RESETCONTENT, 0, 0);
        SendMessageW(combo, CB_ADDSTRING, 0, (LPARAM)L"All Categories");
        int sel = 0;
        for (size_t i = 0; i < g_categories.size(); i++) {
            SendMessageW(combo, CB_ADDSTRING, 0, (LPARAM)g_categories[i].name.c_str());
            if (g_categories[i].name == g_categoryFilter) sel = (int)i + 1;
        }
        SendMessageW(combo, CB_SETCURSEL, sel, 0);
        applyTab();
        InvalidateRect(g_main, nullptr, TRUE);
        return;
    }
    if (job->kind == JOB_CHANGE_PASSWORD) {
        setBusy(false);
        Json j;
        if (job->res.status == 200 && parseJson(job->res.body, j) && j.boolean(L"ok")) {
            wstring fresh = j.s(L"token");
            if (!fresh.empty()) {
                g_token = fresh;
                wstring savedToken, savedUser;
                if (loadRemembered(savedToken, savedUser))
                    saveRemembered(g_token, g_username.empty() ? savedUser : g_username);
            }
            if (const Json* u = j.get(L"user")) applyUser(*u);
            SetWindowTextW(ctl(ID_SET_PASS_CUR), L"");
            SetWindowTextW(ctl(ID_SET_PASS_NEW), L"");
            SetWindowTextW(ctl(ID_SET_PASS_CONFIRM), L"");
            g_passMsgOk = true;
            setText(ID_SET_PASS_MSG, L"Password changed successfully.");
            setText(ID_STATUS, L"Password changed successfully.");
        } else {
            g_passMsgOk = false;
            setText(ID_SET_PASS_MSG,
                apiErrorMessage(job->res, L"Password could not be changed. Please try again."));
        }
        InvalidateRect(ctl(ID_SET_PASS_MSG), nullptr, TRUE);
        return;
    }
    if (job->kind == JOB_FOLDER_DELETE) {
        setBusy(false);
        if (job->res.status == 401) { sessionExpired(); return; }
        Json j;
        if (job->res.status == 200 && parseJson(job->res.body, j) && j.boolean(L"ok")) {
            if (g_categoryFilter == job->folderName) g_categoryFilter.clear();
            setText(ID_STATUS, L"Folder deleted.");
            refreshAll(L"Refreshing...");
        } else {
            // e.g. 409: folder still has products - show the server message with the count.
            MessageBoxW(g_main, apiErrorMessage(job->res, L"Folder could not be deleted.").c_str(),
                        kAppTitle, MB_OK | MB_ICONWARNING);
        }
        return;
    }
    if (job->kind == JOB_SAVE || job->kind == JOB_DELETE) {
        setBusy(false);
        if (job->res.status == 401) { sessionExpired(); return; }
        Json j;
        bool ok = (job->res.status == 200 || job->res.status == 201) &&
                  parseJson(job->res.body, j) && j.boolean(L"ok");
        if (ok) {
            setText(ID_STATUS, job->kind == JOB_SAVE
                ? (job->productId > 0 ? L"Product saved." : L"Product added.")
                : L"Product deleted.");
            g_tab = 1;
            refreshAll(L"Refreshing...");
        } else {
            MessageBoxW(g_main, apiErrorMessage(job->res, L"Something went wrong. Please try again.").c_str(),
                        kAppTitle, MB_OK | MB_ICONWARNING);
        }
        return;
    }
}
static void sessionExpired() {
    g_token.clear();
    saveRemembered(L"", L"");
    g_loggedIn = false;
    showLogin(L"Session expired. Please sign in again.");
}

// ------------------------------------------------------------------ filtering
static vector<const Product*> visibleProducts() {
    vector<const Product*> out;
    wstring q = lowerW(trim(getText(ctl(ID_PROD_SEARCH))));
    for (auto& p : g_products) {
        if (!g_categoryFilter.empty() && p.category != g_categoryFilter) continue;
        if (g_sectionFilter == 1 && p.section == L"decoration") continue;
        if (g_sectionFilter == 2 && p.section != L"decoration") continue;
        if (g_stockFilter != 0) {
            if (p.status != L"active") continue;
            if (g_stockFilter == 1 && (p.stock < 1 || p.stock > 5)) continue;
            if (g_stockFilter == 2 && p.stock != 0) continue;
        }
        if (!q.empty()) {
            wstring hay = lowerW(p.name + L" " + p.category + L" " + p.sku);
            if (hay.find(q) == wstring::npos) continue;
        }
        out.push_back(&p);
    }
    if (g_sortMode == 1)
        std::sort(out.begin(), out.end(), [](const Product* a, const Product* b){
            return lowerW(a->name) < lowerW(b->name); });
    else if (g_sortMode == 2)
        std::sort(out.begin(), out.end(), [](const Product* a, const Product* b){ return a->price < b->price; });
    else if (g_sortMode == 3)
        std::sort(out.begin(), out.end(), [](const Product* a, const Product* b){ return a->price > b->price; });
    else if (g_sortMode == 4)
        std::sort(out.begin(), out.end(), [](const Product* a, const Product* b){ return a->stock < b->stock; });
    return out;
}
static void fillProducts() {
    auto vis = visibleProducts();
    vector<long long> ids;
    for (auto* pr : vis) ids.push_back(pr->id);
    g_visibleProductIds = ids;
    gridSetIds(ID_PROD_LIST, 0, ids);
    setText(ID_PROD_COUNT, std::to_wstring(vis.size()) + L" of " +
            std::to_wstring(g_products.size()) + L" products");
    if (g_stockFilter == 1) setText(ID_PROD_HEADING, L"Low Stock");
    else if (g_stockFilter == 2) setText(ID_PROD_HEADING, L"Out of Stock");
    else if (!g_categoryFilter.empty()) setText(ID_PROD_HEADING, g_categoryFilter);
    else if (g_sectionFilter == 1) setText(ID_PROD_HEADING, L"Products");
    else if (g_sectionFilter == 2) setText(ID_PROD_HEADING, L"Decoration");
    else setText(ID_PROD_HEADING, L"All Products");
    setText(ID_PROD_SUB, L"Tap a card to select it. Edit and Delete are on every card.");
    bool hasSel = gridSelectedId(ID_PROD_LIST) >= 0;
    if (HWND h = ctl(ID_PROD_EDIT)) EnableWindow(h, hasSel && !g_busy);
    if (HWND h = ctl(ID_PROD_DELETE)) EnableWindow(h, hasSel && !g_busy);
}
static void fillDashboard() {
    if (PanelData* hero = panelData(ID_DASH_HERO)) {
        hero->kind = PK_HERO;
        hero->value = L"Welcome back, " + displayName();
        hero->label = L"Products, folders, stock and customers at a glance.";
        hero->sub = L"Live store \u00B7 a1decor.pages.dev";
        if (HWND h = ctl(ID_DASH_HERO)) InvalidateRect(h, nullptr, FALSE);
    }
    long long total = g_hasStats ? stTotal : (long long)g_products.size();
    setStat(ID_STAT_0, L"Total Products", total, IC_BOX, RGB(244,51,151));
    setStat(ID_STAT_1, L"Live Products", stActive, IC_CHECK, RGB(27,158,87));
    setStat(ID_STAT_2, L"Categories", (long long)g_categories.size(), IC_FOLDER, RGB(124,58,237));
    setStat(ID_STAT_3, L"Customers", g_hasStats ? stCustomers : (long long)g_customers.size(),
            IC_USERS, RGB(2,132,199));
    setStat(ID_STAT_4, L"Products Section", g_hasStats ? stProductItems : total - stDecoration,
            IC_TAG, RGB(234,88,12));
    setStat(ID_STAT_5, L"Decoration Items", stDecoration, IC_HEART, RGB(219,39,119));
    g_lowCount = 0; g_outCount = 0;
    for (auto& pr : g_products) {
        if (pr.status != L"active") continue;
        if (pr.stock == 0) g_outCount++;
        else if (pr.stock <= 5) g_lowCount++;
    }
    if (HWND h = ctl(ID_DASH_LOW)) InvalidateRect(h, nullptr, FALSE);
    if (HWND h = ctl(ID_DASH_OUT)) InvalidateRect(h, nullptr, FALSE);
    if (HWND h = ctl(ID_DASH_SECTION_PRODUCTS)) InvalidateRect(h, nullptr, FALSE);
    if (HWND h = ctl(ID_DASH_SECTION_DECORATION)) InvalidateRect(h, nullptr, FALSE);
    vector<long long> recent;
    for (size_t i = 0; i < g_products.size() && recent.size() < 8; i++)
        recent.push_back(g_products[i].id);
    gridSetIds(ID_DASH_LIST, 1, recent);
}
static void fillFolders() {
    vector<long long> ids;
    for (size_t i = 0; i < g_categories.size(); i++) ids.push_back((long long)i);
    gridSetIds(ID_FOLDER_LIST, 2, ids);
    bool hasSel = gridSelectedIndex(ID_FOLDER_LIST) >= 0;
    if (HWND h = ctl(ID_FOLDER_DELETE)) EnableWindow(h, hasSel && !g_busy);
}
static wstring monthKeyIst(int monthsAgo) {
    SYSTEMTIME utc; GetSystemTime(&utc);
    FILETIME ft; SystemTimeToFileTime(&utc, &ft);
    ULARGE_INTEGER v; v.LowPart = ft.dwLowDateTime; v.HighPart = ft.dwHighDateTime;
    v.QuadPart += (ULONGLONG)(5 * 60 + 30) * 60 * 10000000ULL;
    ft.dwLowDateTime = v.LowPart; ft.dwHighDateTime = v.HighPart;
    SYSTEMTIME ist; FileTimeToSystemTime(&ft, &ist);
    int year = ist.wYear, month = ist.wMonth - monthsAgo;
    while (month < 1) { month += 12; year--; }
    wchar_t buf[16];
    swprintf(buf, 16, L"%04d-%02d", year, month);
    return buf;
}
static wstring monthLabel(const wstring& key) {
    static const wchar_t* names[] = { L"January", L"February", L"March", L"April",
        L"May", L"June", L"July", L"August", L"September", L"October",
        L"November", L"December" };
    if (key.size() == 7) {
        int m = _wtoi(key.substr(5, 2).c_str());
        if (m >= 1 && m <= 12) return wstring(names[m - 1]) + L" " + key.substr(0, 4);
    }
    return key;
}
static void fillMonthlyLogins() {
    wstring key = monthKeyIst(g_monthlyPeriod);
    setText(ID_CUST_MONTH_HEADING, monthLabel(key));
    const MonthLogins* found = nullptr;
    for (auto& m : g_monthlyLogins) if (m.month == key) { found = &m; break; }
    if (!found || found->users.empty()) {
        setText(ID_CUST_MONTH_DETAILS,
            L"No logins recorded in " + monthLabel(key) +
            L".\r\nCounting starts from the day this update is published.");
        return;
    }
    wstring details = std::to_wstring(found->total) +
        (found->total == 1 ? L" login in total" : L" logins in total");
    for (auto& u : found->users) {
        wstring who = u.username.empty() ? u.accountType : u.username;
        wstring type = u.accountType;
        if (type.empty())
            type = lowerW(u.username) == L"thedevofweb" ? L"Developer" : L"Owner";
        details += L"\r\n" + who + L" (" + type + L") \u2014 " +
                   std::to_wstring(u.logins) + (u.logins == 1 ? L" login" : L" logins");
    }
    setText(ID_CUST_MONTH_DETAILS, details);
}
static void fillCustomers() {
    setText(ID_CUST_SUB, std::to_wstring(g_customers.size()) + L" registered customers.");
    fillMonthlyLogins();
    vector<long long> ids;
    for (size_t i = 0; i < g_customers.size(); i++) ids.push_back((long long)i);
    gridSetIds(ID_CUST_LIST, 3, ids);
}
static void fillSettings() {
    setText(ID_SET_NAME, displayName());
    setText(ID_SET_TYPE, accountTypeText() + L" Account");
    setText(ID_SET_DETAILS,
        L"Account Type:  " + accountTypeText() + L"\r\n"
        L"Store:  A1 Decoration\r\n"
        L"Live Website:  a1decor.pages.dev\r\n"
        L"Access:  " + accessText());
    setText(ID_SET_DARK, g_dark ? L"On" : L"Off");
    if (HWND h = ctl(ID_SET_DARK)) InvalidateRect(h, nullptr, FALSE);
}

// ------------------------------------------------------------------ thumbnails
#define WM_THUMB_READY (WM_APP + 20)
#define WM_GRID_EDIT (WM_APP + 21)
#define WM_GRID_DELETE (WM_APP + 22)
#define WM_GRID_OPEN_FOLDER (WM_APP + 23)
#define WM_GRID_WHATSAPP (WM_APP + 24)
#define WM_GRID_SELECT (WM_APP + 25)
struct Thumb { Gdiplus::Bitmap* bmp = nullptr; int state = 0; wstring key; }; // 0 none 1 loading 2 done 3 failed
static std::map<long long, Thumb> g_thumbs;
static std::atomic<int> g_thumbInFlight{0};
static wstring thumbKey(const Product& p) {
    wstring k = std::to_wstring(p.imageData.size()) + L":";
    if (!p.imageData.empty()) {
        k += p.imageData.substr(0, 24);
        k += p.imageData.substr(p.imageData.size() > 24 ? p.imageData.size() - 24 : 0);
    }
    return k;
}
static Gdiplus::Bitmap* downscaleBmp(Gdiplus::Bitmap* src, int maxDim) {
    if (!src) return nullptr;
    int w = (int)src->GetWidth(), h = (int)src->GetHeight();
    if (w <= maxDim && h <= maxDim) return src;
    double sc = (double)maxDim / std::max(w, h);
    int nw = std::max(1, (int)lround(w * sc)), nh = std::max(1, (int)lround(h * sc));
    auto* dst = new Gdiplus::Bitmap(nw, nh, PixelFormat32bppARGB);
    Gdiplus::Graphics g(dst);
    g.SetInterpolationMode(Gdiplus::InterpolationModeHighQualityBicubic);
    g.DrawImage(src, 0, 0, nw, nh);
    delete src;
    if (dst->GetLastStatus() != Gdiplus::Ok) { delete dst; return nullptr; }
    return dst;
}
struct ThumbJob { HWND target; long long id; wstring imageData; wstring key; };
struct ThumbDone { long long id; wstring key; vector<BYTE> bytes; };
// Worker threads only fetch bytes. All GDI+ decode happens on the UI thread:
// GDI+ from worker threads can stall painting (seen as black editor window
// and dead inputs under Wine, and it is not worth the risk on Windows).
static DWORD WINAPI thumbThread(LPVOID param) {
    std::unique_ptr<ThumbJob> job((ThumbJob*)param);
    vector<BYTE> bytes;
    const wstring& img = job->imageData;
    if (img.rfind(L"data:image", 0) == 0) {
        size_t comma = img.find(L',');
        if (comma != wstring::npos) bytes = base64Decode(wideToUtf8(img.substr(comma + 1)));
    } else if (img.rfind(L"https://", 0) == 0) {
        size_t slash = img.find(L'/', 8);
        wstring host = img.substr(8, slash == wstring::npos ? wstring::npos : slash - 8);
        wstring path = slash == wstring::npos ? L"/" : img.substr(slash);
        HttpResult r = httpRequest(L"GET", path, "", host == kApiHost ? g_token : L"", host.c_str());
        if (r.status == 200 && r.body.size() <= 12 * 1024 * 1024)
            bytes.assign(r.body.begin(), r.body.end());
    } else if (!img.empty() && img[0] == L'/') {
        HttpResult r = httpRequest(L"GET", img, "", g_token);
        if (r.status == 200 && r.body.size() <= 12 * 1024 * 1024)
            bytes.assign(r.body.begin(), r.body.end());
    }
    g_thumbInFlight--;
    auto* done = new ThumbDone{ job->id, job->key, std::move(bytes) };
    if (!PostMessageW(job->target, WM_THUMB_READY, 0, (LPARAM)done)) delete done;
    return 0;
}
static void requestThumb(HWND target, const Product& p) {
    if (p.imageData.empty()) return;
    wstring key = thumbKey(p);
    Thumb& t = g_thumbs[p.id];
    if (t.key == key && t.state != 0) return;
    if (g_thumbInFlight >= 4) return; // retry on next paint
    delete t.bmp; t.bmp = nullptr; t.state = 1; t.key = key;
    auto* job = new ThumbJob{ target, p.id, p.imageData, key };
    g_thumbInFlight++;
    HANDLE th = CreateThread(nullptr, 0, thumbThread, job, 0, nullptr);
    if (th) CloseHandle(th);
    else { g_thumbInFlight--; t.state = 3; delete job; }
}
static wstring orderIdOf(const Product& p) {
    if (!p.sku.empty()) return p.sku;
    wstring low = lowerW(p.description);
    size_t pos = low.find(L"order id:");
    if (pos == wstring::npos) return L"";
    size_t a = pos + 9;
    while (a < p.description.size() && iswspace(p.description[a])) a++;
    size_t b = a;
    while (b < p.description.size() && p.description[b] != L'.' && p.description[b] != L'\n') b++;
    return trim(p.description.substr(a, b - a));
}

// ------------------------------------------------------------------ card grid / rows control
// mode: 0 product grid, 1 product rows (dashboard recent), 2 folder cards, 3 customer rows
struct GridData {
    int mode = 0;
    vector<long long> ids; // product ids (mode 0/1) or indices (mode 2/3)
    int selected = -1, hover = -1, hoverBtn = 0;
    int scrollY = 0, contentH = 0;
    int downIndex = -1, downBtn = 0;
};
static GridData* gridData(HWND h) { return h ? (GridData*)GetWindowLongPtrW(h, GWLP_USERDATA) : nullptr; }
struct GridGeom { int cols, cardW, cardH, gap, pad; };
static GridGeom gridGeom(HWND hwnd, GridData* d) {
    RECT rc; GetClientRect(hwnd, &rc);
    int W = rc.right / (g_scale > 0 ? g_scale : 1);
    GridGeom gm; gm.gap = 16; gm.pad = 4;
    int avail = std::max(200, W - gm.pad * 2);
    if (d->mode == 0) {
        gm.cols = std::max(1, (avail + gm.gap) / (252 + gm.gap));
        gm.cardW = (avail - (gm.cols - 1) * gm.gap) / gm.cols;
        gm.cardH = 344;
    } else if (d->mode == 2) {
        gm.cols = std::max(1, (avail + gm.gap) / (232 + gm.gap));
        gm.cardW = (avail - (gm.cols - 1) * gm.gap) / gm.cols;
        gm.cardH = 158;
    } else {
        gm.cols = 1; gm.cardW = avail;
        gm.cardH = d->mode == 1 ? 98 : 84;
    }
    return gm;
}
static RECT gridCardRect(HWND hwnd, GridData* d, int index) {
    GridGeom gm = gridGeom(hwnd, d);
    int col = index % gm.cols, row = index / gm.cols;
    int x = gm.pad + col * (gm.cardW + gm.gap);
    int y = gm.pad + row * (gm.cardH + gm.gap) - d->scrollY;
    RECT r{ S(x), S(y), S(x + gm.cardW), S(y + gm.cardH) };
    return r;
}
static void gridUpdateScroll(HWND hwnd, GridData* d) {
    GridGeom gm = gridGeom(hwnd, d);
    int rows = d->ids.empty() ? 0 : (int)((d->ids.size() + gm.cols - 1) / gm.cols);
    d->contentH = rows ? gm.pad * 2 + rows * gm.cardH + (rows - 1) * gm.gap : 0;
    RECT rc; GetClientRect(hwnd, &rc);
    int viewH = (int)(rc.bottom / (g_scale > 0 ? g_scale : 1));
    int maxScroll = std::max(0, d->contentH - viewH);
    d->scrollY = std::max(0, std::min(d->scrollY, maxScroll));
    SCROLLINFO si{}; si.cbSize = sizeof(si);
    si.fMask = SIF_RANGE | SIF_PAGE | SIF_POS;
    si.nMin = 0; si.nMax = std::max(0, d->contentH - 1);
    si.nPage = (UINT)std::max(1, viewH); si.nPos = d->scrollY;
    SetScrollInfo(hwnd, SB_VERT, &si, TRUE);
    EnableScrollBar(hwnd, SB_VERT, maxScroll > 0 ? ESB_ENABLE_BOTH : ESB_DISABLE_BOTH);
}
static const Product* productById(long long id) {
    for (auto& p : g_products) if (p.id == id) return &p;
    return nullptr;
}
static void drawThumbOrPlaceholder(Gdiplus::Graphics& g, HWND hwnd, const Product& p,
                                   Gdiplus::RectF r, float rad) {
    Gdiplus::GraphicsPath clip; roundPath(clip, r, rad);
    Gdiplus::Region oldClip; g.GetClip(&oldClip);
    g.SetClip(&clip, Gdiplus::CombineModeReplace);
    Thumb& t = g_thumbs[p.id];
    if (t.bmp && t.key == thumbKey(p)) {
        float bw = (float)t.bmp->GetWidth(), bh = (float)t.bmp->GetHeight();
        float sc = std::max(r.Width / bw, r.Height / bh);
        float dw = bw * sc, dh = bh * sc;
        g.DrawImage(t.bmp, r.X + (r.Width - dw) / 2, r.Y + (r.Height - dh) / 2, dw, dh);
    } else {
        gradFill(g, r, 0, lerpColor(P().primary, RGB(255,255,255), 0.72),
                 lerpColor(P().primaryDark, RGB(255,255,255), 0.45), 35.0f);
        if (g_logoBmp) {
            float sz = std::min(r.Width, r.Height) * 0.62f;
            Gdiplus::RectF lr(r.X + (r.Width - sz) / 2, r.Y + (r.Height - sz) / 2 - S(8), sz, sz);
            Gdiplus::SolidBrush wb(Gdiplus::Color(235,255,255,255));
            fillRound(g, lr, (float)S(18), wb);
            g.DrawImage(g_logoBmp, lr.X + S(5), lr.Y + S(5), sz - S(10), sz - S(10));
        }
        gpText(g, p.imageData.empty() ? L"No photo" : L"Loading photo...", 11, true,
               Gdiplus::RectF(r.X, r.Y + r.Height - S(26), r.Width, (float)S(20)),
               gpCol(P().primaryDark), Gdiplus::StringAlignmentCenter);
        if (!p.imageData.empty()) requestThumb(hwnd, p);
    }
    g.SetClip(&oldClip, Gdiplus::CombineModeReplace);
}
static void drawMiniButton(Gdiplus::Graphics& g, Gdiplus::RectF r, const wchar_t* text,
                           int icon, bool primary, bool danger, bool hover) {
    if (primary) {
        gradFill(g, r, r.Height / 2, hover ? P().primary : lerpColor(P().primary, RGB(255,255,255), 0.08),
                 P().primaryDark, 20.0f);
    } else {
        Gdiplus::SolidBrush br(gpCol(hover ? P().soft : P().card));
        fillRound(g, r, r.Height / 2, br);
        strokeRound(g, r, r.Height / 2, gpCol(danger ? lerpColor(P().red, RGB(255,255,255), 0.45) : P().border), 1.2f);
    }
    COLORREF tc = primary ? RGB(255,255,255) : (danger ? P().red : (g_dark ? RGB(255,156,203) : P().primaryDark));
    float tw = gpMeasure(g, text, 12, true);
    float total = S(18) + S(6) + tw;
    float ix = r.X + (r.Width - total) / 2;
    drawIcon(g, icon, Gdiplus::RectF(ix, r.Y + (r.Height - S(18)) / 2, (float)S(18), (float)S(18)),
             gpCol(tc), 2.1f);
    gpText(g, text, 12, true, Gdiplus::RectF(ix + S(24), r.Y, tw + S(4), r.Height), gpCol(tc));
}
static void stockPill(Gdiplus::Graphics& g, const Product& p, float right, float y) {
    wstring text; COLORREF fill, tc;
    if (p.status != L"active") { text = L"Inactive"; fill = g_dark ? RGB(74,36,57) : RGB(240,230,236); tc = P().muted; }
    else if (p.stock == 0) { text = L"Out of Stock"; fill = g_dark ? RGB(90,26,26) : RGB(255,226,226); tc = P().red; }
    else if (p.stock <= 5) { text = L"Low Stock \u00B7 " + std::to_wstring(p.stock);
        fill = g_dark ? RGB(92,58,16) : RGB(255,240,214); tc = g_dark ? RGB(255,190,90) : RGB(176,92,0); }
    else { text = L"In Stock \u00B7 " + std::to_wstring(p.stock);
        fill = g_dark ? RGB(18,70,44) : RGB(220,248,232); tc = P().green; }
    float w = gpMeasure(g, text, 10.5f, true) + S(26);
    drawPill(g, Gdiplus::RectF(right - w, y, w, (float)S(24)), fill, text, tc, 10.5f);
}
static void paintGrid(HWND hwnd, HDC dc) {
    GridData* d = gridData(hwnd);
    RECT rc; GetClientRect(hwnd, &rc);
    int W = rc.right, H = rc.bottom;
    HDC mem = CreateCompatibleDC(dc);
    HBITMAP bmp = CreateCompatibleBitmap(dc, std::max(1, W), std::max(1, H));
    HGDIOBJ oldBmp = SelectObject(mem, bmp);
    FillRect(mem, &rc, g_brBg);
    if (d) {
        gridUpdateScroll(hwnd, d);
        Gdiplus::Graphics g(mem);
        g.SetSmoothingMode(Gdiplus::SmoothingModeAntiAlias);
        g.SetInterpolationMode(Gdiplus::InterpolationModeHighQualityBicubic);
        g.SetTextRenderingHint(Gdiplus::TextRenderingHintClearTypeGridFit);
        if (d->ids.empty()) {
            const wchar_t* msg = d->mode == 2 ? L"No folders yet. Tap + Add New Folder to create one."
                : d->mode == 3 ? L"No customers yet."
                : L"No products match. Try another search or filter, or add a new product.";
            float cw = std::min<float>((float)W - S(40), (float)S(560));
            Gdiplus::RectF card((W - cw) / 2, (float)S(36), cw, (float)S(150));
            cardShadow(g, card, (float)S(22));
            Gdiplus::SolidBrush cb(gpCol(P().card)); fillRound(g, card, (float)S(22), cb);
            strokeRound(g, card, (float)S(22), gpCol(P().border), 1.2f);
            if (g_logoBmp) {
                float sz = (float)S(62);
                g.DrawImage(g_logoBmp, card.X + (card.Width - sz) / 2, card.Y + S(16), sz, sz);
            }
            gpText(g, msg, 12.5f, true,
                   Gdiplus::RectF(card.X + S(24), card.Y + S(88), card.Width - S(48), (float)S(48)),
                   gpCol(P().muted), Gdiplus::StringAlignmentCenter,
                   Gdiplus::StringAlignmentCenter, true);
        }
        for (int i = 0; i < (int)d->ids.size(); i++) {
            RECT cr = gridCardRect(hwnd, d, i);
            if (cr.bottom < 0 || cr.top > H) continue;
            Gdiplus::RectF r((float)cr.left + S(2), (float)cr.top + S(2),
                             (float)(cr.right - cr.left) - S(4), (float)(cr.bottom - cr.top) - S(4));
            bool sel = i == d->selected, hov = i == d->hover;
            cardShadow(g, r, (float)S(20));
            Gdiplus::SolidBrush cb(gpCol(P().card)); fillRound(g, r, (float)S(20), cb);
            strokeRound(g, r, (float)S(20),
                        gpCol(sel ? P().primary : (hov ? lerpColor(P().primary, RGB(255,255,255), 0.45) : P().border)),
                        sel ? 2.4f : 1.2f);
            if (d->mode == 0 || d->mode == 1) {
                const Product* pp = productById(d->ids[i]);
                if (!pp) continue;
                const Product& p = *pp;
                wstring oid = orderIdOf(p);
                if (d->mode == 0) {
                    Gdiplus::RectF photo(r.X + S(10), r.Y + S(10), r.Width - S(20), (float)S(134));
                    drawThumbOrPlaceholder(g, hwnd, p, photo, (float)S(16));
                    // section badge on photo
                    wstring sec = p.section == L"decoration" ? L"Decoration" : L"Product";
                    float sw = gpMeasure(g, sec, 11, true) + S(22);
                    drawPill(g, Gdiplus::RectF(photo.X + S(10), photo.Y + S(10), sw, (float)S(24)),
                             p.section == L"decoration" ? P().primaryDark : RGB(255,255,255), sec,
                             p.section == L"decoration" ? RGB(255,255,255) : P().primaryDark, 11);
                    float ty = photo.Y + photo.Height + S(10);
                    gpText(g, p.name, 13.5f, true,
                           Gdiplus::RectF(r.X + S(16), ty, r.Width - S(32), (float)S(42)),
                           gpCol(P().text), Gdiplus::StringAlignmentNear,
                           Gdiplus::StringAlignmentNear, true);
                    gpText(g, p.category, 11.5f, false,
                           Gdiplus::RectF(r.X + S(16), ty + S(42), r.Width - S(32), (float)S(20)),
                           gpCol(P().muted));
                    float cy = ty + S(64);
                    if (!oid.empty()) {
                        float ow = gpMeasure(g, L"Order ID: " + oid, 10.5f, true) + S(26);
                        drawPill(g, Gdiplus::RectF(r.X + S(16), cy, ow, (float)S(24)),
                                 P().soft, L"Order ID: " + oid, P().primaryDark, 10.5f);
                    }
                    stockPill(g, p, r.X + r.Width - S(16), cy);
                    float py = cy + S(32);
                    gpText(g, money(p.price), 16, true,
                           Gdiplus::RectF(r.X + S(16), py, r.Width * 0.45f, (float)S(28)),
                           gpCol(g_dark ? RGB(255,156,203) : P().primaryDark));
                    if (p.mrp > p.price && p.mrp > 0) {
                        int off = (int)lround(100.0 * (p.mrp - p.price) / p.mrp);
                        wstring mrp = money(p.mrp) + L"  " + std::to_wstring(off) + L"% off";
                        gpText(g, mrp, 11.5f, true,
                               Gdiplus::RectF(r.X + r.Width * 0.42f, py + S(4), r.Width * 0.58f - S(16), (float)S(22)),
                               gpCol(P().green), Gdiplus::StringAlignmentFar);
                    }
                    float by = r.Y + r.Height - S(50);
                    float bw = (r.Width - S(32) - S(10)) / 2;
                    drawMiniButton(g, Gdiplus::RectF(r.X + S(16), by, bw, (float)S(38)),
                                   L"Edit", IC_PENCIL, true, false, hov && d->hoverBtn == 1);
                    drawMiniButton(g, Gdiplus::RectF(r.X + S(26) + bw, by, bw, (float)S(38)),
                                   L"Delete", IC_TRASH, false, true, hov && d->hoverBtn == 2);
                } else {
                    Gdiplus::RectF photo(r.X + S(12), r.Y + S(12), (float)S(72), (float)S(72));
                    drawThumbOrPlaceholder(g, hwnd, p, photo, (float)S(16));
                    float tx = r.X + S(100);
                    float tw = std::max<float>((float)S(140), r.Width - S(100) - S(300));
                    gpText(g, p.name, 13.5f, true,
                           Gdiplus::RectF(tx, r.Y + S(14), tw, (float)S(24)), gpCol(P().text));
                    wstring meta = p.category + (oid.empty() ? L"" : L"   \u00B7   Order ID: " + oid) +
                                   (p.section == L"decoration" ? L"   \u00B7   Decoration" : L"   \u00B7   Product");
                    gpText(g, meta, 11.5f, false,
                           Gdiplus::RectF(tx, r.Y + S(40), tw, (float)S(20)), gpCol(P().muted));
                    gpText(g, money(p.price), 15, true,
                           Gdiplus::RectF(tx, r.Y + S(60), (float)S(150), (float)S(26)),
                           gpCol(g_dark ? RGB(255,156,203) : P().primaryDark));
                    if (p.mrp > p.price && p.mrp > 0) {
                        int off = (int)lround(100.0 * (p.mrp - p.price) / p.mrp);
                        gpText(g, money(p.mrp) + L"  " + std::to_wstring(off) + L"% off", 11.5f, true,
                               Gdiplus::RectF(tx + S(110), r.Y + S(64), (float)S(170), (float)S(20)),
                               gpCol(P().green));
                    }
                    stockPill(g, p, r.X + r.Width - S(226), r.Y + S(16));
                    float by = r.Y + (r.Height - S(40)) / 2;
                    drawMiniButton(g, Gdiplus::RectF(r.X + r.Width - S(208), by, (float)S(92), (float)S(40)),
                                   L"Edit", IC_PENCIL, true, false, hov && d->hoverBtn == 1);
                    drawMiniButton(g, Gdiplus::RectF(r.X + r.Width - S(106), by, (float)S(92), (float)S(40)),
                                   L"Delete", IC_TRASH, false, true, hov && d->hoverBtn == 2);
                }
            } else if (d->mode == 2) {
                int idx = (int)d->ids[i];
                if (idx < 0 || idx >= (int)g_categories.size()) continue;
                const Category& c = g_categories[idx];
                Gdiplus::RectF ir(r.X + S(18), r.Y + S(18), (float)S(58), (float)S(58));
                gradFill(g, ir, (float)S(18), lerpColor(P().primary, RGB(255,255,255), 0.78),
                         lerpColor(P().primary, RGB(255,255,255), 0.55), 35.0f);
                drawIcon(g, IC_FOLDER, Gdiplus::RectF(ir.X + S(13), ir.Y + S(13), (float)S(32), (float)S(32)),
                         gpCol(P().primaryDark), 2.4f);
                wstring sec = c.section == L"decoration" ? L"Decoration" : L"Products";
                float sw = gpMeasure(g, sec, 11, true) + S(22);
                drawPill(g, Gdiplus::RectF(r.X + r.Width - S(16) - sw, r.Y + S(18), sw, (float)S(24)),
                         c.section == L"decoration" ? P().primaryDark : P().soft, sec,
                         c.section == L"decoration" ? RGB(255,255,255) : P().primaryDark, 11);
                gpText(g, c.name, 15, true,
                       Gdiplus::RectF(r.X + S(18), r.Y + S(88), r.Width - S(36), (float)S(28)),
                       gpCol(P().text));
                gpText(g, std::to_wstring(c.count) + L" items   \u00B7   Double-click to open", 11.5f, false,
                       Gdiplus::RectF(r.X + S(18), r.Y + S(118), r.Width - S(36), (float)S(22)),
                       gpCol(P().muted));
            } else {
                int idx = (int)d->ids[i];
                if (idx < 0 || idx >= (int)g_customers.size()) continue;
                const Customer& c = g_customers[idx];
                wstring initials;
                for (size_t k = 0; k < c.name.size() && initials.size() < 2; k++)
                    if (k == 0 || c.name[k - 1] == L' ') initials += towupper(c.name[k]);
                if (initials.empty()) initials = L"C";
                Gdiplus::RectF av(r.X + S(16), r.Y + (r.Height - S(52)) / 2, (float)S(52), (float)S(52));
                gradFill(g, av, (float)S(26), P().sidebarTop, P().sidebarBottom, 35.0f);
                gpText(g, initials, 15, true, av, Gdiplus::Color(255,255,255,255),
                       Gdiplus::StringAlignmentCenter);
                float tx = r.X + S(84);
                gpText(g, c.name.empty() ? L"Customer" : c.name, 13.5f, true,
                       Gdiplus::RectF(tx, r.Y + S(14), r.Width - S(320), (float)S(24)), gpCol(P().text));
                wstring joined = c.created.size() >= 10 ? c.created.substr(0, 10) : c.created;
                gpText(g, c.mobile + (joined.empty() ? L"" : L"   \u00B7   Joined " + joined), 11.5f, false,
                       Gdiplus::RectF(tx, r.Y + S(42), r.Width - S(320), (float)S(20)), gpCol(P().muted));
                drawMiniButton(g, Gdiplus::RectF(r.X + r.Width - S(178), r.Y + (r.Height - S(42)) / 2,
                                                 (float)S(162), (float)S(42)),
                               L"WhatsApp", IC_PHONE, true, false, hov && d->hoverBtn == 1);
            }
        }
    }
    BitBlt(dc, 0, 0, W, H, mem, 0, 0, SRCCOPY);
    SelectObject(mem, oldBmp);
    DeleteObject(bmp);
    DeleteDC(mem);
}
static int gridHit(HWND hwnd, GridData* d, int mx, int my, int& btn) {
    btn = 0;
    for (int i = 0; i < (int)d->ids.size(); i++) {
        RECT cr = gridCardRect(hwnd, d, i);
        POINT pt{ mx, my };
        if (!PtInRect(&cr, pt)) continue;
        int x = (mx - cr.left) / (g_scale > 0 ? g_scale : 1);
        int y = (my - cr.top) / (g_scale > 0 ? g_scale : 1);
        int cw = (cr.right - cr.left) / (g_scale > 0 ? g_scale : 1);
        int ch = (cr.bottom - cr.top) / (g_scale > 0 ? g_scale : 1);
        if (d->mode == 0) {
            if (y >= ch - 52 && y <= ch - 10) {
                float bw = (cw - 42) / 2.0f;
                if (x >= 16 && x <= 16 + bw) btn = 1;
                else if (x >= 26 + bw && x <= cw - 16) btn = 2;
            }
        } else if (d->mode == 1) {
            if (y >= (ch - 42) / 2 && y <= (ch + 42) / 2) {
                if (x >= cw - 210 && x <= cw - 114) btn = 1;
                else if (x >= cw - 108 && x <= cw - 12) btn = 2;
            }
        } else if (d->mode == 3) {
            if (x >= cw - 180 && x <= cw - 14 && y >= (ch - 44) / 2 && y <= (ch + 44) / 2) btn = 1;
        }
        return i;
    }
    return -1;
}
static void gridSelect(HWND hwnd, GridData* d, int index, bool notify = true) {
    d->selected = index;
    InvalidateRect(hwnd, nullptr, FALSE);
    if (notify && GetParent(hwnd))
        PostMessageW(GetParent(hwnd), WM_GRID_SELECT, (WPARAM)GetDlgCtrlID(hwnd), (LPARAM)index);
}
static LRESULT CALLBACK gridProc(HWND hwnd, UINT msg, WPARAM wp, LPARAM lp) {
    GridData* d = gridData(hwnd);
    switch (msg) {
        case WM_NCCREATE:
            SetWindowLongPtrW(hwnd, GWLP_USERDATA, (LONG_PTR)new GridData());
            return DefWindowProcW(hwnd, msg, wp, lp);
        case WM_DESTROY: delete d; return 0;
        case WM_ERASEBKGND: return 1;
        case WM_PAINT: {
            PAINTSTRUCT ps; HDC dc = BeginPaint(hwnd, &ps);
            paintGrid(hwnd, dc);
            EndPaint(hwnd, &ps);
            return 0;
        }
        case WM_THUMB_READY: {
            std::unique_ptr<ThumbDone> done((ThumbDone*)lp);
            Thumb& t = g_thumbs[done->id];
            if (t.key == done->key) {
                Gdiplus::Bitmap* bmp = done->bytes.empty() ? nullptr
                    : downscaleBmp(bitmapFromBytes(done->bytes.data(), done->bytes.size()), 480);
                delete t.bmp; t.bmp = bmp;
                t.state = t.bmp ? 2 : 3;
            }
            InvalidateRect(hwnd, nullptr, FALSE);
            // more thumbnails may now fit under the concurrency cap
            if (HWND other = ctl(ID_DASH_LIST); other && other != hwnd)
                InvalidateRect(other, nullptr, FALSE);
            if (HWND other = ctl(ID_PROD_LIST); other && other != hwnd)
                InvalidateRect(other, nullptr, FALSE);
            return 0;
        }
        case WM_SIZE:
            if (d) { gridUpdateScroll(hwnd, d); InvalidateRect(hwnd, nullptr, FALSE); }
            return 0;
        case WM_MOUSEMOVE: {
            if (!d) break;
            int btn; int idx = gridHit(hwnd, d, LOWORD(lp), HIWORD(lp), btn);
            if (idx != d->hover || btn != d->hoverBtn) {
                d->hover = idx; d->hoverBtn = btn;
                InvalidateRect(hwnd, nullptr, FALSE);
            }
            TRACKMOUSEEVENT tme{ sizeof(tme), TME_LEAVE, hwnd, 0 };
            TrackMouseEvent(&tme);
            SetCursor(LoadCursorW(nullptr, idx >= 0 ? IDC_HAND : IDC_ARROW));
            return 0;
        }
        case WM_MOUSELEAVE:
            if (d && d->hover != -1) { d->hover = -1; d->hoverBtn = 0; InvalidateRect(hwnd, nullptr, FALSE); }
            return 0;
        case WM_LBUTTONDOWN: {
            if (!d) break;
            SetFocus(hwnd);
            int btn; int idx = gridHit(hwnd, d, LOWORD(lp), HIWORD(lp), btn);
            d->downIndex = idx; d->downBtn = btn;
            if (idx >= 0) gridSelect(hwnd, d, idx);
            return 0;
        }
        case WM_LBUTTONUP: {
            if (!d) break;
            int btn; int idx = gridHit(hwnd, d, LOWORD(lp), HIWORD(lp), btn);
            if (idx >= 0 && idx == d->downIndex && btn != 0 && btn == d->downBtn) {
                HWND parent = GetParent(hwnd);
                long long id = d->ids[idx];
                if (d->mode == 0 || d->mode == 1)
                    PostMessageW(parent, btn == 1 ? WM_GRID_EDIT : WM_GRID_DELETE, 0, (LPARAM)id);
                else if (d->mode == 3 && btn == 1)
                    PostMessageW(parent, WM_GRID_WHATSAPP, 0, (LPARAM)id);
            }
            d->downIndex = -1; d->downBtn = 0;
            return 0;
        }
        case WM_LBUTTONDBLCLK: {
            if (!d) break;
            int btn; int idx = gridHit(hwnd, d, LOWORD(lp), HIWORD(lp), btn);
            if (idx >= 0) {
                gridSelect(hwnd, d, idx);
                HWND parent = GetParent(hwnd);
                long long id = d->ids[idx];
                if (d->mode == 0 || d->mode == 1) PostMessageW(parent, WM_GRID_EDIT, 0, (LPARAM)id);
                else if (d->mode == 2) PostMessageW(parent, WM_GRID_OPEN_FOLDER, 0, (LPARAM)id);
                else if (d->mode == 3) PostMessageW(parent, WM_GRID_WHATSAPP, 0, (LPARAM)id);
            }
            return 0;
        }
        case WM_MOUSEWHEEL: {
            if (!d) break;
            int delta = GET_WHEEL_DELTA_WPARAM(wp);
            d->scrollY -= delta / 2;
            gridUpdateScroll(hwnd, d);
            InvalidateRect(hwnd, nullptr, FALSE);
            return 0;
        }
        case WM_VSCROLL: {
            if (!d) break;
            RECT rc; GetClientRect(hwnd, &rc);
            int page = std::max(60, (int)(rc.bottom / (g_scale > 0 ? g_scale : 1)) - 40);
            switch (LOWORD(wp)) {
                case SB_LINEUP: d->scrollY -= 48; break;
                case SB_LINEDOWN: d->scrollY += 48; break;
                case SB_PAGEUP: d->scrollY -= page; break;
                case SB_PAGEDOWN: d->scrollY += page; break;
                case SB_THUMBTRACK: case SB_THUMBPOSITION: {
                    SCROLLINFO si{}; si.cbSize = sizeof(si); si.fMask = SIF_TRACKPOS;
                    GetScrollInfo(hwnd, SB_VERT, &si);
                    d->scrollY = si.nTrackPos; break; }
                case SB_TOP: d->scrollY = 0; break;
                case SB_BOTTOM: d->scrollY = d->contentH; break;
            }
            gridUpdateScroll(hwnd, d);
            InvalidateRect(hwnd, nullptr, FALSE);
            return 0;
        }
        case WM_KEYDOWN: {
            if (!d || d->ids.empty()) break;
            GridGeom gm = gridGeom(hwnd, d);
            int sel = d->selected < 0 ? 0 : d->selected;
            bool handled = true;
            switch (wp) {
                case VK_RIGHT: sel = std::min((int)d->ids.size() - 1, sel + 1); break;
                case VK_LEFT: sel = std::max(0, sel - 1); break;
                case VK_DOWN: sel = std::min((int)d->ids.size() - 1, sel + gm.cols); break;
                case VK_UP: sel = std::max(0, sel - gm.cols); break;
                case VK_HOME: sel = 0; break;
                case VK_END: sel = (int)d->ids.size() - 1; break;
                case VK_RETURN: {
                    HWND parent = GetParent(hwnd);
                    long long id = d->ids[sel];
                    if (d->mode == 0 || d->mode == 1) PostMessageW(parent, WM_GRID_EDIT, 0, (LPARAM)id);
                    else if (d->mode == 2) PostMessageW(parent, WM_GRID_OPEN_FOLDER, 0, (LPARAM)id);
                    else PostMessageW(parent, WM_GRID_WHATSAPP, 0, (LPARAM)id);
                    return 0; }
                case VK_DELETE:
                    if ((d->mode == 0 || d->mode == 1) && d->selected >= 0)
                        PostMessageW(GetParent(hwnd), WM_GRID_DELETE, 0, (LPARAM)d->ids[d->selected]);
                    return 0;
                default: handled = false; break;
            }
            if (handled) {
                gridSelect(hwnd, d, sel);
                RECT cr = gridCardRect(hwnd, d, sel);
                RECT rc; GetClientRect(hwnd, &rc);
                if (cr.top < 0) d->scrollY += (int)(cr.top / (g_scale > 0 ? g_scale : 1)) - 8;
                else if (cr.bottom > rc.bottom)
                    d->scrollY += (int)((cr.bottom - rc.bottom) / (g_scale > 0 ? g_scale : 1)) + 8;
                gridUpdateScroll(hwnd, d);
                InvalidateRect(hwnd, nullptr, FALSE);
                return 0;
            }
            break;
        }
        case WM_GETDLGCODE: return DLGC_WANTARROWS;
    }
    return DefWindowProcW(hwnd, msg, wp, lp);
}
static void gridSetIds(int controlId, int mode, const vector<long long>& ids) {
    HWND h = ctl(controlId);
    GridData* d = gridData(h);
    if (!d) return;
    long long keepId = (d->selected >= 0 && d->selected < (int)d->ids.size())
        ? d->ids[d->selected] : -1;
    d->mode = mode;
    d->ids = ids;
    d->selected = -1;
    for (int i = 0; i < (int)ids.size(); i++)
        if (ids[i] == keepId) { d->selected = i; break; }
    gridUpdateScroll(h, d);
    InvalidateRect(h, nullptr, FALSE);
}
static int gridSelectedIndex(int controlId) {
    GridData* d = gridData(ctl(controlId));
    return d ? d->selected : -1;
}
static long long gridSelectedId(int controlId) {
    GridData* d = gridData(ctl(controlId));
    if (!d || d->selected < 0 || d->selected >= (int)d->ids.size()) return -1;
    return d->ids[d->selected];
}

// ------------------------------------------------------------------ layout
enum {
    ID_LOGIN_TITLE = 200, ID_LOGIN_SUB, ID_LOGIN_LBL_USER, ID_LOGIN_LBL_PASS, ID_LOGIN_FOOTER,
    ID_SET_LBL_DARK, ID_PROD_LBL_SEARCH
};
static const int kSidebarW = 232;
static const int kAllControlIds[] = {
    ID_LOGIN_CARD, ID_LOGIN_HERO, ID_LOGIN_TITLE, ID_LOGIN_SUB, ID_LOGIN_LBL_USER, ID_LOGIN_LBL_PASS,
    ID_LOGIN_USER, ID_LOGIN_PASS, ID_LOGIN_SHOW, ID_LOGIN_REMEMBER, ID_LOGIN_BTN, ID_LOGIN_ERROR,
    ID_LOGIN_FOOTER,
    ID_NAV_DASH, ID_NAV_PRODUCTS, ID_NAV_FOLDERS, ID_NAV_CUSTOMERS, ID_NAV_SETTINGS,
    ID_SIGNOUT, ID_REFRESH, ID_STATUS,
    ID_DASH_HEADING, ID_DASH_SUB, ID_DASH_WARN, ID_DASH_ADD, ID_DASH_RECENT_LABEL, ID_DASH_LIST,
    ID_DASH_LOW, ID_DASH_OUT, ID_DASH_HERO, ID_DASH_SECTION_PRODUCTS, ID_DASH_SECTION_DECORATION,
    ID_DASH_CHOOSE_LABEL,
    ID_STAT_0, ID_STAT_1, ID_STAT_2, ID_STAT_3, ID_STAT_4, ID_STAT_5,
    ID_PROD_HEADING, ID_PROD_SUB, ID_PROD_SEARCH, ID_PROD_SECTION, ID_PROD_CATEGORY, ID_PROD_SORT,
    ID_PROD_ADD, ID_PROD_EDIT, ID_PROD_DELETE, ID_PROD_LIST, ID_PROD_COUNT, ID_PROD_STOCK_CLEAR,
    ID_FOLDER_LIST, ID_FOLDER_HEADING, ID_FOLDER_SUB, ID_FOLDER_ADD, ID_FOLDER_DELETE,
    ID_CUST_LIST, ID_CUST_HEADING, ID_CUST_SUB, ID_CUST_WHATSAPP,
    ID_CUST_MONTH_CARD, ID_CUST_MONTH_TITLE, ID_CUST_MONTH_SUB,
    ID_CUST_MONTH_THIS, ID_CUST_MONTH_PREV, ID_CUST_MONTH_HEADING, ID_CUST_MONTH_DETAILS,
    ID_SET_HEADING, ID_SET_CARD, ID_SET_NAME, ID_SET_TYPE, ID_SET_DETAILS, ID_SET_LBL_DARK,
    ID_SET_DARK, ID_SET_STORE, ID_SET_REFRESH, ID_SET_SIGNOUT, ID_SET_VERSION, ID_SET_APP_CARD,
    ID_SET_PASS_CARD, ID_SET_PASS_TITLE, ID_SET_PASS_SUB, ID_SET_PASS_EYE,
    ID_SET_PASS_LBL_CUR, ID_SET_PASS_CUR, ID_SET_PASS_LBL_NEW, ID_SET_PASS_NEW,
    ID_SET_PASS_LBL_CONFIRM, ID_SET_PASS_CONFIRM, ID_SET_PASS_MSG, ID_SET_PASS_BTN
};
static void layout() {
    RECT rc; GetClientRect(g_main, &rc);
    int W = (int)(rc.right / g_scale), H = (int)(rc.bottom / g_scale);
    g_layoutVisible.clear();
    if (!g_loggedIn) {
        int totalW = std::min(W - 48, 900), cardH = std::min(H - 40, 560);
        int cx = std::max(16, (W - totalW) / 2), cy = std::max(16, (H - cardH) / 2);
        int heroW = totalW * 42 / 100;
        int fx = cx + heroW, fw = totalW - heroW;
        place(ID_LOGIN_HERO, cx, cy, heroW, cardH);
        place(ID_LOGIN_CARD, fx, cy, fw, cardH);
        int ix = fx + 44, iw = fw - 88;
        place(ID_LOGIN_TITLE, ix, cy + 40, iw, 38);
        place(ID_LOGIN_SUB, ix, cy + 80, iw, 24);
        place(ID_LOGIN_LBL_USER, ix, cy + 126, iw, 20);
        place(ID_LOGIN_USER, ix, cy + 148, iw, 44);
        place(ID_LOGIN_LBL_PASS, ix, cy + 208, iw, 20);
        place(ID_LOGIN_PASS, ix, cy + 230, iw - 104, 44);
        place(ID_LOGIN_SHOW, ix + iw - 96, cy + 230, 96, 44);
        place(ID_LOGIN_REMEMBER, ix, cy + 288, 190, 28);
        place(ID_LOGIN_ERROR, ix, cy + 322, iw, 42);
        place(ID_LOGIN_BTN, ix, cy + 372, iw, 52);
        place(ID_LOGIN_FOOTER, ix, cy + 438, iw, 22);
    } else {
        int navIds[] = { ID_NAV_DASH, ID_NAV_PRODUCTS, ID_NAV_FOLDERS, ID_NAV_CUSTOMERS, ID_NAV_SETTINGS };
        for (int i = 0; i < 5; i++)
            place(navIds[i], 16, 138 + i * 58, kSidebarW - 32, 48);
        place(ID_SIGNOUT, 16, H - 64, kSidebarW - 32, 46);
        int x = kSidebarW + 28, cw = std::max(340, W - kSidebarW - 56);
        place(ID_REFRESH, W - 28 - 132, 22, 132, 42);
        place(ID_STATUS, x, H - 32, cw, 22);
        if (g_tab == 0) {
            place(ID_DASH_HERO, x, 18, cw, 118);
            place(ID_DASH_ADD, x + cw - 228, 84, 192, 42);
            int gap = 14, sw = (cw - gap * 2) / 3, sh = 92;
            int statIds[] = { ID_STAT_0, ID_STAT_1, ID_STAT_2, ID_STAT_3, ID_STAT_4, ID_STAT_5 };
            for (int i = 0; i < 6; i++)
                place(statIds[i], x + (i % 3) * (sw + gap), 150 + (i / 3) * (sh + gap), sw, sh);
            int y = 150 + 2 * (sh + gap) + 4;
            place(ID_DASH_CHOOSE_LABEL, x, y, cw, 26);
            int halfW = (cw - gap) / 2;
            place(ID_DASH_SECTION_PRODUCTS, x, y + 30, halfW, 66);
            place(ID_DASH_SECTION_DECORATION, x + halfW + gap, y + 30, cw - halfW - gap, 66);
            place(ID_DASH_LOW, x, y + 108, halfW, 62);
            place(ID_DASH_OUT, x + halfW + gap, y + 108, cw - halfW - gap, 62);
            place(ID_DASH_RECENT_LABEL, x, y + 184, cw, 28);
            place(ID_DASH_LIST, x, y + 214, cw, std::max(90, H - (y + 214) - 40));
        } else if (g_tab == 1) {
            place(ID_PROD_HEADING, x, 20, cw - 150, 38);
            place(ID_PROD_SUB, x, 58, cw - 150, 22);
            int searchW = std::max(200, cw - 170 - 220 - 190 - 36);
            place(ID_PROD_SEARCH, x, 92, searchW, 42);
            place(ID_PROD_SECTION, x + searchW + 12, 92, 170, 300);
            place(ID_PROD_CATEGORY, x + searchW + 194, 92, 220, 320);
            place(ID_PROD_SORT, x + searchW + 426, 92, 190, 300);
            place(ID_PROD_ADD, x, 146, 216, 46);
            place(ID_PROD_EDIT, x + 228, 146, 160, 46);
            place(ID_PROD_DELETE, x + 400, 146, 140, 46);
            place(ID_PROD_COUNT, x + 556, 158, 200, 24);
            place(ID_PROD_STOCK_CLEAR, x + cw - 216, 146, 216, 46, g_stockFilter != 0);
            place(ID_PROD_LIST, x, 206, cw, std::max(120, H - 206 - 40));
        } else if (g_tab == 2) {
            place(ID_FOLDER_HEADING, x, 20, cw - 150, 38);
            place(ID_FOLDER_SUB, x, 58, cw, 22);
            place(ID_FOLDER_ADD, x, 92, 232, 46);
            place(ID_FOLDER_DELETE, x + 244, 92, 200, 46);
            place(ID_FOLDER_LIST, x, 152, cw, std::max(120, H - 152 - 40));
        } else if (g_tab == 3) {
            place(ID_CUST_HEADING, x, 20, cw - 150, 38);
            place(ID_CUST_SUB, x, 58, cw, 22);
            int cardW = std::min(cw, 780);
            place(ID_CUST_MONTH_CARD, x, 90, cardW, 196);
            place(ID_CUST_MONTH_TITLE, x + 26, 104, cardW - 52, 28);
            place(ID_CUST_MONTH_SUB, x + 26, 132, cardW - 52, 22);
            place(ID_CUST_MONTH_THIS, x + 26, 160, 176, 40);
            place(ID_CUST_MONTH_PREV, x + 214, 160, 196, 40);
            place(ID_CUST_MONTH_HEADING, x + 26, 206, 320, 34);
            place(ID_CUST_MONTH_DETAILS, x + 360, 202, cardW - 386, 72);
            place(ID_CUST_WHATSAPP, x, 300, 232, 46);
            place(ID_CUST_LIST, x, 358, cw, std::max(100, H - 358 - 40));
        } else {
            place(ID_SET_HEADING, x, 20, cw - 150, 38);
            bool showPass = !g_isDeveloper;
            int cardW = std::min(520, (cw - 16) / 2);
            int cardH = 372;
            place(ID_SET_CARD, x, 76, cardW, cardH);
            place(ID_SET_NAME, x + 30, 104, cardW - 60, 36);
            place(ID_SET_TYPE, x + 30, 142, cardW - 60, 24);
            place(ID_SET_DETAILS, x + 30, 186, cardW - 60, 116);
            place(ID_SET_LBL_DARK, x + 30, 382, 220, 28);
            place(ID_SET_DARK, x + cardW - 138, 376, 108, 40);
            if (showPass) {
                int px = x + cardW + 16;
                place(ID_SET_PASS_CARD, px, 76, cardW, cardH);
                place(ID_SET_PASS_TITLE, px + 30, 98, cardW - 60, 30);
                place(ID_SET_PASS_SUB, px + 30, 128, cardW - 60, 22);
                place(ID_SET_PASS_LBL_CUR, px + 30, 158, cardW - 60, 20);
                place(ID_SET_PASS_CUR, px + 30, 180, cardW - 60, 40);
                place(ID_SET_PASS_LBL_NEW, px + 30, 228, cardW - 60, 20);
                place(ID_SET_PASS_NEW, px + 30, 250, cardW - 60, 40);
                place(ID_SET_PASS_LBL_CONFIRM, px + 30, 298, cardW - 60, 20);
                place(ID_SET_PASS_CONFIRM, px + 30, 320, cardW - 164, 40);
                place(ID_SET_PASS_EYE, px + cardW - 126, 320, 96, 40);
                place(ID_SET_PASS_MSG, px + 30, 366, cardW - 60, 24);
                place(ID_SET_PASS_BTN, px + 30, 394, cardW - 60, 42);
            } else {
                int px = x + cardW + 16;
                place(ID_SET_APP_CARD, px, 76, cardW, cardH);
            }
            int by = 76 + cardH + 18;
            place(ID_SET_STORE, x, by, 248, 48);
            place(ID_SET_REFRESH, x + 262, by, 208, 48);
            place(ID_SET_SIGNOUT, x, by + 62, 248, 48);
            place(ID_SET_VERSION, x + 262, by + 76, 380, 22);
        }
    }
    int navAll[] = { ID_NAV_DASH, ID_NAV_PRODUCTS, ID_NAV_FOLDERS, ID_NAV_CUSTOMERS, ID_NAV_SETTINGS };
    for (int id : navAll) if (HWND h = ctl(id)) InvalidateRect(h, nullptr, FALSE);
    // Hide only controls that are not part of the current view.
    // (Never hide-then-show everything: that killed focus/selection in
    //  the field the user was typing in on every resize/refresh.)
    for (int id : kAllControlIds) {
        bool visible = false;
        for (int v : g_layoutVisible) if (v == id) { visible = true; break; }
        if (!visible) {
            showCtl(id, false);
            // Move hidden decorative panels offscreen: under Wine a hidden
            // panel's X window could still swallow clicks over that strip.
            if (isPanelId(id)) if (HWND h = ctl(id))
                SetWindowPos(h, nullptr, -10000, -10000, 1, 1,
                             SWP_NOACTIVATE | SWP_NOZORDER | SWP_HIDEWINDOW);
        }
    }
    InvalidateRect(g_main, nullptr, FALSE);
}
static void applyTab() {
    if (!g_loggedIn) return;
    if (g_tab == 0) fillDashboard();
    else if (g_tab == 1) fillProducts();
    else if (g_tab == 2) fillFolders();
    else if (g_tab == 3) fillCustomers();
    else fillSettings();
    layout();
}
static void showLogin(const wstring& error) {
    g_loggedIn = false;
    if (!error.empty()) setText(ID_LOGIN_ERROR, error);
    layout();
    SetFocus(ctl(ID_LOGIN_USER));
}
static void showMain() {
    g_loggedIn = true;
    g_tab = 0;
    applyTab();
}

// ------------------------------------------------------------------ drawing helpers
static void drawRoundButton(HDC dc, RECT rc, COLORREF fill, COLORREF textColor,
                            const wstring& text, HFONT font, COLORREF cornerBg,
                            bool border = false, int icon = -1, bool hover = false,
                            bool pressed = false, bool gradient = false) {
    HBRUSH bg = CreateSolidBrush(cornerBg);
    FillRect(dc, &rc, bg); DeleteObject(bg);
    Gdiplus::Graphics g(dc);
    g.SetSmoothingMode(Gdiplus::SmoothingModeAntiAlias);
    g.SetTextRenderingHint(Gdiplus::TextRenderingHintClearTypeGridFit);
    Gdiplus::RectF r((float)rc.left + 1, (float)rc.top + 1,
                     (float)(rc.right - rc.left) - 2, (float)(rc.bottom - rc.top) - 2);
    float rad = std::min<float>((float)S(16), r.Height / 2);
    if (gradient && !pressed) {
        Gdiplus::RectF sr(r.X, r.Y + S(3), r.Width, r.Height);
        Gdiplus::SolidBrush sh(Gdiplus::Color(70, 190, 30, 110));
        fillRound(g, sr, rad, sh);
        gradFill(g, r, rad, hover ? lerpColor(fill, RGB(255,255,255), 0.14) : fill,
                 P().primaryDark, 20.0f);
    } else {
        COLORREF f = hover && !pressed ? lerpColor(fill, RGB(255,255,255), g_dark ? 0.10 : 0.35) : fill;
        Gdiplus::SolidBrush br(gpCol(f));
        fillRound(g, r, rad, br);
        if (border) strokeRound(g, r, rad, gpCol(P().border), 1.2f);
    }
    SetBkMode(dc, TRANSPARENT);
    SelectObject(dc, font);
    SetTextColor(dc, textColor);
    if (icon >= 0) {
        SIZE sz{}; GetTextExtentPoint32W(dc, text.c_str(), (int)text.size(), &sz);
        int total = S(20) + S(8) + sz.cx;
        int ix = rc.left + ((rc.right - rc.left) - total) / 2;
        int iy = rc.top + ((rc.bottom - rc.top) - S(20)) / 2;
        drawIcon(g, icon, Gdiplus::RectF((float)ix, (float)iy, (float)S(20), (float)S(20)),
                 gpCol(textColor), 2.1f);
        RECT tr{ ix + S(28), rc.top, rc.right, rc.bottom };
        DrawTextW(dc, text.c_str(), -1, &tr, DT_LEFT | DT_SINGLELINE | DT_VCENTER);
    } else {
        DrawTextW(dc, text.c_str(), -1, &rc, DT_CENTER | DT_SINGLELINE | DT_VCENTER);
    }
}
static bool isNavId(int id) {
    return id == ID_NAV_DASH || id == ID_NAV_PRODUCTS || id == ID_NAV_FOLDERS ||
           id == ID_NAV_CUSTOMERS || id == ID_NAV_SETTINGS;
}
static int navTabForId(int id) {
    switch (id) {
        case ID_NAV_DASH: return 0; case ID_NAV_PRODUCTS: return 1;
        case ID_NAV_FOLDERS: return 2; case ID_NAV_CUSTOMERS: return 3;
        default: return 4;
    }
}
static int navIconForId(int id) {
    switch (id) {
        case ID_NAV_DASH: return IC_GRID; case ID_NAV_PRODUCTS: return IC_BOX;
        case ID_NAV_FOLDERS: return IC_FOLDER; case ID_NAV_CUSTOMERS: return IC_USERS;
        default: return IC_GEAR;
    }
}
static void paintMain(HWND hwnd, HDC dc) {
    RECT rc; GetClientRect(hwnd, &rc);
    int W = rc.right, H = rc.bottom;
    HDC mem = CreateCompatibleDC(dc);
    HBITMAP bmp = CreateCompatibleBitmap(dc, std::max(1, W), std::max(1, H));
    HGDIOBJ oldBmp = SelectObject(mem, bmp);
    FillRect(mem, &rc, g_brBg);
    {
        Gdiplus::Graphics g(mem);
        g.SetSmoothingMode(Gdiplus::SmoothingModeAntiAlias);
        g.SetInterpolationMode(Gdiplus::InterpolationModeHighQualityBicubic);
        g.SetTextRenderingHint(Gdiplus::TextRenderingHintClearTypeGridFit);
        if (!g_loggedIn) {
            // soft pink backdrop decorations behind the split login card
            Gdiplus::SolidBrush c1(gpCol(lerpColor(P().primary, RGB(255,255,255), g_dark ? 0.72 : 0.82), 120));
            Gdiplus::SolidBrush c2(gpCol(lerpColor(P().primary, RGB(255,255,255), g_dark ? 0.80 : 0.90), 120));
            g.FillEllipse(&c1, (float)-S(140), (float)-S(160), (float)S(420), (float)S(420));
            g.FillEllipse(&c2, (float)W - S(260), (float)H - S(240), (float)S(440), (float)S(440));
            g.FillEllipse(&c2, (float)W - S(180), (float)-S(120), (float)S(300), (float)S(300));
        } else {
            int sw = S(kSidebarW);
            Gdiplus::RectF side(0, 0, (float)sw, (float)H);
            Gdiplus::LinearGradientBrush sbr(side, gpCol(P().sidebarTop), gpCol(P().sidebarBottom), 55.0f);
            g.FillRectangle(&sbr, side);
            Gdiplus::SolidBrush c1(Gdiplus::Color(38, 255, 255, 255));
            Gdiplus::SolidBrush c2(Gdiplus::Color(24, 255, 255, 255));
            g.FillEllipse(&c1, (float)sw - S(90), (float)-S(70), (float)S(180), (float)S(180));
            g.FillEllipse(&c2, (float)-S(70), (float)H - S(300), (float)S(190), (float)S(190));
            // logo squircle
            float lsz = (float)S(62);
            Gdiplus::RectF lr((float)S(18), (float)S(20), lsz, lsz);
            Gdiplus::SolidBrush wb(Gdiplus::Color(255,255,255,255));
            fillRound(g, lr, (float)S(18), wb);
            if (g_logoBmp) g.DrawImage(g_logoBmp, lr.X + S(5), lr.Y + S(5), lsz - S(10), lsz - S(10));
            gpText(g, L"A1 Decoration", 15, true,
                   Gdiplus::RectF((float)S(92), (float)S(26), (float)sw - S(100), (float)S(28)),
                   Gdiplus::Color(255,255,255,255));
            gpText(g, L"Admin Panel", 11.5f, false,
                   Gdiplus::RectF((float)S(92), (float)S(54), (float)sw - S(100), (float)S(22)),
                   Gdiplus::Color(230,255,255,255));
            gpText(g, L"MENU", 10, true,
                   Gdiplus::RectF((float)S(22), (float)S(106), (float)sw - S(40), (float)S(20)),
                   Gdiplus::Color(200,255,255,255));
            // account card above sign out
            Gdiplus::RectF ac((float)S(16), (float)H - S(150), (float)sw - S(32), (float)S(72));
            Gdiplus::SolidBrush ab(Gdiplus::Color(52, 255, 255, 255));
            fillRound(g, ac, (float)S(18), ab);
            strokeRound(g, ac, (float)S(18), Gdiplus::Color(70,255,255,255), 1.0f);
            wstring initials;
            wstring dn = displayName();
            for (size_t k = 0; k < dn.size() && initials.size() < 2; k++)
                if (k == 0 || dn[k - 1] == L' ') initials += towupper(dn[k]);
            if (initials.empty()) initials = L"A1";
            Gdiplus::RectF av(ac.X + S(12), ac.Y + S(12), (float)S(48), (float)S(48));
            Gdiplus::SolidBrush avb(Gdiplus::Color(255,255,255,255));
            fillRound(g, av, (float)S(24), avb);
            gpText(g, initials, 14, true, av, gpCol(P().primaryDark),
                   Gdiplus::StringAlignmentCenter);
            gpText(g, dn, 12.5f, true,
                   Gdiplus::RectF(ac.X + S(70), ac.Y + S(12), ac.Width - S(80), (float)S(24)),
                   Gdiplus::Color(255,255,255,255));
            gpText(g, accountTypeText() + L" Account", 11, false,
                   Gdiplus::RectF(ac.X + S(70), ac.Y + S(38), ac.Width - S(80), (float)S(20)),
                   Gdiplus::Color(230,255,255,255));
        }
        // pink focus ring around the focused edit/combo (drawn behind it)
        HWND focus = GetFocus();
        if (focus && GetParent(focus) == hwnd) {
            wchar_t cls[64] = L"";
            GetClassNameW(focus, cls, 64);
            if (wcscmp(cls, L"Edit") == 0 || wcscmp(cls, L"ComboBox") == 0) {
                RECT fr; GetWindowRect(focus, &fr);
                POINT tl{ fr.left, fr.top }; ScreenToClient(hwnd, &tl);
                Gdiplus::RectF ring((float)tl.x - S(3), (float)tl.y - S(3),
                                    (float)(fr.right - fr.left) + S(6),
                                    (float)(fr.bottom - fr.top) + S(6));
                strokeRound(g, ring, (float)S(8), gpCol(P().primary), 2.2f);
            }
        }
    }
    BitBlt(dc, 0, 0, W, H, mem, 0, 0, SRCCOPY);
    SelectObject(mem, oldBmp);
    DeleteObject(bmp);
    DeleteDC(mem);
}

// ------------------------------------------------------------------ product editor
enum {
    ED_NAME = 300, ED_CATEGORY, ED_RADIO_PRODUCT, ED_RADIO_DECORATION, ED_ORDERID,
    ED_PRICE, ED_MRP, ED_STOCK, ED_LIVE, ED_DESC, ED_PHOTO, ED_CHOOSE, ED_REMOVE_PHOTO,
    ED_SAVE, ED_DELETE, ED_CANCEL, ED_TITLE, ED_PHOTO_NOTE, ED_CREATE_FOLDER,
    ED_LBL_NAME, ED_LBL_CATEGORY, ED_LBL_SECTION, ED_LBL_ORDERID, ED_LBL_PRICE,
    ED_LBL_MRP, ED_LBL_STOCK, ED_LBL_DESC, ED_SECTION_NOTE
};
struct PhotoData { Gdiplus::Bitmap* bmp = nullptr; wstring note; };
static LRESULT CALLBACK photoProc(HWND hwnd, UINT msg, WPARAM wp, LPARAM lp) {
    PhotoData* d = (PhotoData*)GetWindowLongPtrW(hwnd, GWLP_USERDATA);
    if (msg == WM_NCCREATE) {
        SetWindowLongPtrW(hwnd, GWLP_USERDATA, (LONG_PTR)new PhotoData());
        return DefWindowProcW(hwnd, msg, wp, lp);
    }
    if (msg == WM_NCHITTEST) return HTTRANSPARENT;
    if (msg == WM_ERASEBKGND) return 1;
    if (msg == WM_DESTROY) { if (d) { delete d->bmp; delete d; } return 0; }
    if (msg == WM_PAINT) {
        PAINTSTRUCT ps; HDC dc = BeginPaint(hwnd, &ps);
        RECT rc; GetClientRect(hwnd, &rc);
        FillRect(dc, &rc, g_brBg);
        {
            Gdiplus::Graphics gg(dc);
            gg.SetSmoothingMode(Gdiplus::SmoothingModeAntiAlias);
            Gdiplus::RectF rr((float)rc.left + 2, (float)rc.top + 2,
                              (float)(rc.right - rc.left) - 4, (float)(rc.bottom - rc.top) - 4);
            cardShadow(gg, rr, (float)S(18));
            Gdiplus::SolidBrush cb(gpCol(P().soft));
            fillRound(gg, rr, (float)S(18), cb);
            strokeRound(gg, rr, (float)S(18), gpCol(P().border), 1.2f);
            if (!(d && d->bmp) && g_logoBmp) {
                float sz = (float)S(84);
                gg.DrawImage(g_logoBmp, rr.X + (rr.Width - sz) / 2, rr.Y + S(34), sz, sz);
            }
        }
        if (d && d->bmp) {
            Gdiplus::Graphics g(dc);
            g.SetInterpolationMode(Gdiplus::InterpolationModeHighQualityBicubic);
            int bw = (int)d->bmp->GetWidth(), bh = (int)d->bmp->GetHeight();
            double scale = std::min((double)(rc.right - S(16)) / bw, (double)(rc.bottom - S(16)) / bh);
            int dw = (int)(bw * scale), dh = (int)(bh * scale);
            g.DrawImage(d->bmp, (rc.right - dw) / 2, (rc.bottom - dh) / 2, dw, dh);
        } else {
            SetBkMode(dc, TRANSPARENT);
            SelectObject(dc, fBody);
            SetTextColor(dc, P().muted);
            wstring note = (d && !d->note.empty()) ? d->note : L"No photo yet";
            RECT tr = rc; InflateRect(&tr, -S(14), -S(10)); tr.top += S(96);
            DrawTextW(dc, note.c_str(), -1, &tr, DT_CENTER | DT_WORDBREAK | DT_VCENTER);
        }
        EndPaint(hwnd, &ps);
        return 0;
    }
    return DefWindowProcW(hwnd, msg, wp, lp);
}
#define WM_PHOTO_READY (WM_APP + 2)
#define WM_EDITOR_DONE (WM_APP + 3)
struct EditorState {
    HWND hwnd = nullptr;
    long long productId = 0;
    vector<wstring> folderNames; // folder combo index -> folder name ([0] = placeholder)
    wstring imageData;
    int action = 0; // 0 cancel 1 save 2 delete
    string bodyUtf8;
    bool done = false;
};
static EditorState* g_editor = nullptr;
static void openFolderDialog(HWND owner, bool fromEditor, const wstring& defaultSection);

static wstring extractOrderId(const wstring& desc, wstring& restOut) {
    wstring low = lowerW(desc);
    size_t pos = low.find(L"order id:");
    if (pos == wstring::npos) { restOut = desc; return L""; }
    size_t start = pos + 9;
    while (start < desc.size() && iswspace(desc[start])) start++;
    size_t end = start;
    while (end < desc.size() && desc[end] != L'.' && desc[end] != L'\n') end++;
    wstring oid = trim(desc.substr(start, end - start));
    size_t segEnd = end;
    if (segEnd < desc.size() && desc[segEnd] == L'.') segEnd++;
    restOut = trim(desc.substr(0, pos) + L" " + desc.substr(segEnd));
    return oid;
}
struct PhotoDone { vector<BYTE> bytes; };
static DWORD WINAPI photoFetchThread(LPVOID param) {
    std::unique_ptr<wstring> holder((wstring*)param);
    wstring img = *holder;
    HttpResult r;
    if (img.rfind(L"https://", 0) == 0) {
        size_t slash = img.find(L'/', 8);
        wstring host = img.substr(8, slash == wstring::npos ? wstring::npos : slash - 8);
        wstring path = slash == wstring::npos ? L"/" : img.substr(slash);
        r = httpRequest(L"GET", path, "", host == kApiHost ? g_token : L"", host.c_str());
    } else if (!img.empty() && img[0] == L'/') {
        r = httpRequest(L"GET", img, "", g_token);
    }
    auto* done = new PhotoDone();
    if (r.status == 200 && r.body.size() <= 12 * 1024 * 1024)
        done->bytes.assign(r.body.begin(), r.body.end());
    if (!g_editor || !g_editor->hwnd ||
        !PostMessageW(g_editor->hwnd, WM_PHOTO_READY, 0, (LPARAM)done))
        delete done;
    return 0;
}
static void editorSetPhotoBitmap(Gdiplus::Bitmap* bmp, const wstring& note = L"") {
    HWND ph = GetDlgItem(g_editor->hwnd, ED_PHOTO);
    PhotoData* d = (PhotoData*)GetWindowLongPtrW(ph, GWLP_USERDATA);
    if (d) { delete d->bmp; d->bmp = bmp; d->note = note; }
    InvalidateRect(ph, nullptr, TRUE);
}
static bool editorIsDecoration(HWND hwnd) {
    return SendMessageW(GetDlgItem(hwnd, ED_RADIO_DECORATION), BM_GETCHECK, 0, 0) == BST_CHECKED;
}
// Folder combo lists only folders of the chosen section; index 0 is the
// "Select Folder" placeholder, so saving without a folder can be blocked.
static void editorRefillFolders(HWND hwnd, const wstring& selectName) {
    HWND combo = GetDlgItem(hwnd, ED_CATEGORY);
    wstring section = editorIsDecoration(hwnd) ? L"decoration" : L"product";
    SendMessageW(combo, CB_RESETCONTENT, 0, 0);
    g_editor->folderNames.clear();
    SendMessageW(combo, CB_ADDSTRING, 0, (LPARAM)L"Select Folder");
    g_editor->folderNames.push_back(L"");
    int sel = 0;
    for (auto& c : g_categories) {
        if (c.section != section) continue;
        wstring label = c.name + L"  (" + std::to_wstring(c.count) + L" items)";
        SendMessageW(combo, CB_ADDSTRING, 0, (LPARAM)label.c_str());
        g_editor->folderNames.push_back(c.name);
        if (c.name == selectName) sel = (int)g_editor->folderNames.size() - 1;
    }
    SendMessageW(combo, CB_SETCURSEL, sel, 0);
}
static wstring editorSelectedFolder(HWND hwnd) {
    int sel = (int)SendMessageW(GetDlgItem(hwnd, ED_CATEGORY), CB_GETCURSEL, 0, 0);
    if (sel <= 0 || sel >= (int)g_editor->folderNames.size()) return L"";
    return g_editor->folderNames[sel];
}
static void editorFolderCreated(const wstring& name, const wstring& section) {
    if (!g_editor || !g_editor->hwnd) return;
    bool decoration = section == L"decoration";
    SendMessageW(GetDlgItem(g_editor->hwnd, ED_RADIO_PRODUCT), BM_SETCHECK,
                 decoration ? BST_UNCHECKED : BST_CHECKED, 0);
    SendMessageW(GetDlgItem(g_editor->hwnd, ED_RADIO_DECORATION), BM_SETCHECK,
                 decoration ? BST_CHECKED : BST_UNCHECKED, 0);
    editorRefillFolders(g_editor->hwnd, name); // auto-select the new folder
}
static void editorLayout(HWND hwnd) {
    auto placeEd = [&](int id, int x, int y, int w, int h, bool show = true) {
        HWND c = GetDlgItem(hwnd, id);
        if (!c) return;
        MoveWindow(c, S(x), S(y), S(w), S(h), TRUE);
        ShowWindow(c, show ? SW_SHOW : SW_HIDE);
    };
    bool editing = g_editor->productId > 0;
    placeEd(ED_TITLE, 28, 20, 500, 36);
    placeEd(ED_PHOTO, 28, 66, 250, 210);
    placeEd(ED_CHOOSE, 28, 286, 250, 42);
    placeEd(ED_REMOVE_PHOTO, 28, 336, 250, 42);
    placeEd(ED_PHOTO_NOTE, 28, 386, 250, 60);
    int x = 306, w = 420;
    placeEd(ED_LBL_NAME, x, 66, w, 20);
    placeEd(ED_NAME, x, 88, w, 34);
    placeEd(ED_LBL_CATEGORY, x, 130, w, 20);
    placeEd(ED_CATEGORY, x, 152, 250, 220);
    placeEd(ED_CREATE_FOLDER, x + 262, 152, 158, 34);
    placeEd(ED_LBL_SECTION, x, 196, w, 20);
    placeEd(ED_RADIO_PRODUCT, x, 218, 200, 30);
    placeEd(ED_RADIO_DECORATION, x + 212, 218, 208, 30);
    placeEd(ED_SECTION_NOTE, x, 250, w, 20);
    placeEd(ED_LBL_ORDERID, x, 278, 200, 20);
    placeEd(ED_ORDERID, x, 300, 200, 34);
    placeEd(ED_LIVE, x + 220, 306, 200, 28);
    placeEd(ED_LBL_PRICE, x, 342, 130, 20);
    placeEd(ED_PRICE, x, 364, 130, 34);
    placeEd(ED_LBL_MRP, x + 145, 342, 130, 20);
    placeEd(ED_MRP, x + 145, 364, 130, 34);
    placeEd(ED_LBL_STOCK, x + 290, 342, 130, 20);
    placeEd(ED_STOCK, x + 290, 364, 130, 34);
    placeEd(ED_LBL_DESC, x, 406, w, 20);
    placeEd(ED_DESC, x, 428, w, 92);
    placeEd(ED_SAVE, x, 536, 200, 48);
    placeEd(ED_CANCEL, x + 212, 536, 208, 48);
    placeEd(ED_DELETE, 28, 536, 250, 48, editing);
}
static LRESULT CALLBACK editorProc(HWND hwnd, UINT msg, WPARAM wp, LPARAM lp) {
    switch (msg) {
        case WM_CREATE: return 0;
        case WM_ERASEBKGND: {
            RECT rc; GetClientRect(hwnd, &rc);
            FillRect((HDC)wp, &rc, g_brBg);
            return 1;
        }
        case WM_PAINT: {
            PAINTSTRUCT ps; HDC dc = BeginPaint(hwnd, &ps);
            RECT rc; GetClientRect(hwnd, &rc);
            FillRect(dc, &rc, g_brBg);
            Gdiplus::Graphics g(dc);
            g.SetSmoothingMode(Gdiplus::SmoothingModeAntiAlias);
            Gdiplus::RectF hdr(0, 0, (float)rc.right, (float)S(58));
            Gdiplus::LinearGradientBrush hb(hdr, gpCol(P().sidebarTop), gpCol(P().sidebarBottom), 20.0f);
            g.FillRectangle(&hb, hdr);
            Gdiplus::SolidBrush c1(Gdiplus::Color(40,255,255,255));
            g.FillEllipse(&c1, (float)rc.right - S(110), (float)-S(60), (float)S(150), (float)S(150));
            if (g_logoBmp) {
                float sz = (float)S(42);
                Gdiplus::RectF lr((float)rc.right - S(62), (float)S(8), sz, sz);
                Gdiplus::SolidBrush wb(Gdiplus::Color(255,255,255,255));
                fillRound(g, lr, (float)S(12), wb);
                g.DrawImage(g_logoBmp, lr.X + 3, lr.Y + 3, sz - 6, sz - 6);
            }
            EndPaint(hwnd, &ps);
            return 0;
        }
        case WM_PHOTO_READY: {
            std::unique_ptr<PhotoDone> done((PhotoDone*)lp);
            Gdiplus::Bitmap* bmp = done->bytes.empty() ? nullptr
                : bitmapFromBytes(done->bytes.data(), done->bytes.size());
            editorSetPhotoBitmap(bmp, bmp ? L"" : L"Photo could not be loaded.");
            return 0;
        }
        case WM_CTLCOLORBTN:
        case WM_CTLCOLORSTATIC: {
            HDC dc = (HDC)wp;
            SetBkMode(dc, TRANSPARENT);
            int id = GetDlgCtrlID((HWND)lp);
            if (id == ED_TITLE) {
                SetTextColor(dc, RGB(255,255,255));
                return (LRESULT)GetStockObject(NULL_BRUSH);
            }
            SetTextColor(dc, id == ED_LBL_NAME || id == ED_LBL_CATEGORY || id == ED_LBL_SECTION ||
                             id == ED_LBL_ORDERID || id == ED_LBL_PRICE || id == ED_LBL_MRP ||
                             id == ED_LBL_STOCK || id == ED_LBL_DESC ? P().text : P().muted);
            return (LRESULT)g_brBg;
        }
        case WM_CTLCOLOREDIT: {
            HDC dc = (HDC)wp;
            SetBkColor(dc, P().card);
            SetTextColor(dc, P().text);
            return (LRESULT)g_brCard;
        }
        case WM_DRAWITEM: {
            auto* di = (DRAWITEMSTRUCT*)lp;
            if (di->CtlType != ODT_BUTTON) break;
            wstring text = getText(di->hwndItem);
            bool pressed = (di->itemState & ODS_SELECTED) != 0;
            bool hover = isHover(di->hwndItem);
            if (di->CtlID == ED_SAVE)
                drawRoundButton(di->hDC, di->rcItem, pressed ? P().primaryDark : P().primary,
                                RGB(255,255,255), text, fBodyBold, P().bg, false,
                                IC_CHECK, hover, pressed, true);
            else if (di->CtlID == ED_DELETE)
                drawRoundButton(di->hDC, di->rcItem, P().card, P().red, text, fBodyBold,
                                P().bg, true, IC_TRASH, hover, pressed);
            else if (di->CtlID == ED_CHOOSE)
                drawRoundButton(di->hDC, di->rcItem, pressed ? P().border : P().soft,
                                g_dark ? RGB(255,156,203) : P().primaryDark, text, fBodyBold,
                                P().bg, false, IC_PLUS, hover, pressed);
            else
                drawRoundButton(di->hDC, di->rcItem, pressed ? P().border : P().soft,
                                g_dark ? RGB(255,156,203) : P().primaryDark, text, fBodyBold,
                                P().bg, false, -1, hover, pressed);
            return TRUE;
        }
        case WM_COMMAND: {
            int id = LOWORD(wp);
            if (id == ED_RADIO_PRODUCT || id == ED_RADIO_DECORATION) {
                // Keep the folder only if it belongs to the newly chosen section.
                editorRefillFolders(hwnd, editorSelectedFolder(hwnd));
            } else if (id == ED_CREATE_FOLDER) {
                openFolderDialog(hwnd, true, editorIsDecoration(hwnd) ? L"decoration" : L"product");
            } else if (id == ED_CANCEL) { g_editor->action = 0; DestroyWindow(hwnd); }
            else if (id == ED_DELETE) {
                wstring name = getText(GetDlgItem(hwnd, ED_NAME));
                wstring text = L"Are you sure you want to delete \"" + name + L"\"? This cannot be undone.";
                if (MessageBoxW(hwnd, text.c_str(), L"Delete product?",
                                MB_YESNO | MB_ICONWARNING | MB_DEFBUTTON2) == IDYES) {
                    g_editor->action = 2; DestroyWindow(hwnd);
                }
            } else if (id == ED_CHOOSE) {
                wchar_t file[MAX_PATH] = L"";
                OPENFILENAMEW ofn{};
                ofn.lStructSize = sizeof(ofn);
                ofn.hwndOwner = hwnd;
                ofn.lpstrFilter = L"Images\0*.jpg;*.jpeg;*.png;*.webp;*.bmp;*.gif\0All files\0*.*\0";
                ofn.lpstrFile = file;
                ofn.nMaxFile = MAX_PATH;
                ofn.lpstrTitle = L"Choose product photo";
                ofn.Flags = OFN_FILEMUSTEXIST | OFN_PATHMUSTEXIST;
                if (GetOpenFileNameW(&ofn)) {
                    wstring uri = photoFileToDataUri(file);
                    if (uri.empty()) {
                        MessageBoxW(hwnd, L"That photo could not be prepared. Please choose a JPG or PNG photo.",
                                    kAppTitle, MB_OK | MB_ICONWARNING);
                    } else {
                        g_editor->imageData = uri;
                        size_t comma = uri.find(L',');
                        auto bytes = base64Decode(wideToUtf8(uri.substr(comma + 1)));
                        editorSetPhotoBitmap(bitmapFromBytes(bytes.data(), bytes.size()));
                        SetWindowTextW(GetDlgItem(hwnd, ED_PHOTO_NOTE),
                            L"New photo selected. It will upload when you save.");
                    }
                }
            } else if (id == ED_REMOVE_PHOTO) {
                g_editor->imageData.clear();
                editorSetPhotoBitmap(nullptr, L"No photo");
                SetWindowTextW(GetDlgItem(hwnd, ED_PHOTO_NOTE), L"Photo removed. Save to apply.");
            } else if (id == ED_SAVE) {
                wstring name = trim(getText(GetDlgItem(hwnd, ED_NAME)));
                wstring category = editorSelectedFolder(hwnd);
                if (name.size() < 2) {
                    MessageBoxW(hwnd, L"Product name is required.", kAppTitle, MB_OK | MB_ICONWARNING);
                    SetFocus(GetDlgItem(hwnd, ED_NAME)); return 0;
                }
                if (category.empty()) {
                    MessageBoxW(hwnd, L"Please select a folder for this product, "
                        L"or tap + Create New Folder to make one first.",
                        kAppTitle, MB_OK | MB_ICONWARNING);
                    SetFocus(GetDlgItem(hwnd, ED_CATEGORY)); return 0;
                }
                bool decoration = SendMessageW(GetDlgItem(hwnd, ED_RADIO_DECORATION), BM_GETCHECK, 0, 0) == BST_CHECKED;
                bool live = SendMessageW(GetDlgItem(hwnd, ED_LIVE), BM_GETCHECK, 0, 0) == BST_CHECKED;
                wstring orderId = trim(getText(GetDlgItem(hwnd, ED_ORDERID)));
                wstring desc = trim(getText(GetDlgItem(hwnd, ED_DESC)));
                if (!orderId.empty())
                    desc = L"Order ID: " + orderId + L"." + (desc.empty() ? L"" : L" " + desc);
                long long price = parseMoneyEdit(getText(GetDlgItem(hwnd, ED_PRICE)));
                long long mrp = parseMoneyEdit(getText(GetDlgItem(hwnd, ED_MRP)));
                long long stock = parseMoneyEdit(getText(GetDlgItem(hwnd, ED_STOCK)));
                wstring body = L"{\"name\":\"" + jsonEscape(name) +
                    L"\",\"category\":\"" + jsonEscape(category) +
                    L"\",\"price\":" + std::to_wstring(price) +
                    L",\"mrp\":" + std::to_wstring(mrp) +
                    L",\"stock\":" + std::to_wstring(stock) +
                    L",\"status\":\"" + (live ? L"active" : L"inactive") +
                    L"\",\"section\":\"" + (decoration ? L"decoration" : L"product") +
                    L"\",\"description\":\"" + jsonEscape(desc) +
                    L"\",\"image_data\":\"" + jsonEscape(g_editor->imageData) + L"\"}";
                g_editor->bodyUtf8 = wideToUtf8(body);
                g_editor->action = 1;
                DestroyWindow(hwnd);
            }
            return 0;
        }
        case WM_CLOSE:
            g_editor->action = 0;
            DestroyWindow(hwnd);
            return 0;
        case WM_DESTROY: {
            EditorState* state = g_editor;
            g_editor = nullptr;
            if (state) {
                state->hwnd = nullptr;
                EnableWindow(g_main, TRUE);
                SetForegroundWindow(g_main);
                PostMessageW(g_main, WM_EDITOR_DONE, 0, (LPARAM)state);
            }
            return 0;
        }
    }
    return DefWindowProcW(hwnd, msg, wp, lp);
}
static void openEditor(const Product* existing) {
    if (g_editor && g_editor->hwnd) { SetForegroundWindow(g_editor->hwnd); return; }
    EditorState* statePtr = new EditorState();
    EditorState& state = *statePtr;
    state.productId = existing ? existing->id : 0;
    state.imageData = existing ? existing->imageData : L"";
    g_editor = statePtr;
    int w = S(782), h = S(640);
    RECT mr; GetWindowRect(g_main, &mr);
    int x = mr.left + ((mr.right - mr.left) - w) / 2;
    int y = mr.top + std::max(0, (int)(((mr.bottom - mr.top) - h) / 2));
    HWND hwnd = CreateWindowExW(0, L"A1Editor",
        existing ? L"Edit Product" : L"Add Product",
        WS_OVERLAPPED | WS_CAPTION | WS_SYSMENU, x, y, w, h,
        g_main, nullptr, GetModuleHandleW(nullptr), nullptr);
    state.hwnd = hwnd;
    ShowWindow(hwnd, SW_SHOW);
    UpdateWindow(hwnd);
    auto ed = [&](const wchar_t* cls, const wchar_t* text, DWORD style, int id, HFONT font) {
        HWND c = CreateWindowExW(0, cls, text,
            WS_CHILD | WS_VISIBLE | WS_CLIPSIBLINGS | style, 0, 0, 10, 10,
            hwnd, (HMENU)(INT_PTR)id, GetModuleHandleW(nullptr), nullptr);
        if (font) SendMessageW(c, WM_SETFONT, (WPARAM)font, TRUE);
        if (wcscmp(cls, L"BUTTON") == 0 && (style & BS_OWNERDRAW))
            SetWindowSubclass(c, hoverSubProc, 1, 0);
        return c;
    };
    ed(L"STATIC", existing ? L"Edit Product" : L"Add Product", SS_LEFT, ED_TITLE, fHeading);
    ed(L"A1Photo", L"", 0, ED_PHOTO, nullptr);
    ed(L"BUTTON", L"Choose Product Photo", BS_OWNERDRAW | WS_TABSTOP, ED_CHOOSE, fBodyBold);
    ed(L"BUTTON", L"Remove Photo", BS_OWNERDRAW | WS_TABSTOP, ED_REMOVE_PHOTO, fBodyBold);
    ed(L"STATIC", existing && !existing->imageData.empty()
            ? L"Current photo is kept unless you choose a new one." : L"Photo is optional.",
        SS_LEFT, ED_PHOTO_NOTE, fSmall);
    ed(L"STATIC", L"Product Name", SS_LEFT, ED_LBL_NAME, fBodyBold);
    HWND nameEd = CreateWindowExW(WS_EX_CLIENTEDGE, L"EDIT", L"",
        WS_CHILD | WS_VISIBLE | WS_TABSTOP | ES_AUTOHSCROLL, 0, 0, 10, 10,
        hwnd, (HMENU)ED_NAME, GetModuleHandleW(nullptr), nullptr);
    SendMessageW(nameEd, WM_SETFONT, (WPARAM)fBody, TRUE);
    SendMessageW(nameEd, EM_SETMARGINS, EC_LEFTMARGIN | EC_RIGHTMARGIN, MAKELONG(S(8), S(8)));
    SetWindowSubclass(nameEd, inputSubProc, 2, 0);
    ed(L"STATIC", L"Category Folder *", SS_LEFT, ED_LBL_CATEGORY, fBodyBold);
    HWND catCombo = CreateWindowExW(0, L"COMBOBOX", L"",
        WS_CHILD | WS_VISIBLE | WS_TABSTOP | CBS_DROPDOWNLIST | WS_VSCROLL,
        0, 0, 10, 10, hwnd, (HMENU)ED_CATEGORY, GetModuleHandleW(nullptr), nullptr);
    SendMessageW(catCombo, WM_SETFONT, (WPARAM)fBody, TRUE);
    SendMessageW(catCombo, CB_SETITEMHEIGHT, (WPARAM)-1, S(30));
    SendMessageW(catCombo, CB_SETITEMHEIGHT, 0, S(28));
    SetWindowSubclass(catCombo, inputSubProc, 2, 0);
    ed(L"BUTTON", L"+ Create New Folder", BS_OWNERDRAW | WS_TABSTOP, ED_CREATE_FOLDER, fBodyBold);
    ed(L"STATIC", L"Section - where should this item appear?", SS_LEFT, ED_LBL_SECTION, fBodyBold);
    ed(L"BUTTON", L"Product", BS_AUTORADIOBUTTON | WS_GROUP | WS_TABSTOP, ED_RADIO_PRODUCT, fBodyBold);
    ed(L"BUTTON", L"Decoration", BS_AUTORADIOBUTTON | WS_TABSTOP, ED_RADIO_DECORATION, fBodyBold);
    ed(L"STATIC", L"Product = bags, stationery and catalogue items. Decoration = decor items and setups.",
        SS_LEFT, ED_SECTION_NOTE, fSmall);
    ed(L"STATIC", L"Order ID (optional)", SS_LEFT, ED_LBL_ORDERID, fBodyBold);
    auto numEdit = [&](int id) {
        HWND c = CreateWindowExW(WS_EX_CLIENTEDGE, L"EDIT", L"0",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | ES_AUTOHSCROLL | ES_NUMBER, 0, 0, 10, 10,
            hwnd, (HMENU)(INT_PTR)id, GetModuleHandleW(nullptr), nullptr);
        SendMessageW(c, WM_SETFONT, (WPARAM)fBody, TRUE);
        SendMessageW(c, EM_SETMARGINS, EC_LEFTMARGIN | EC_RIGHTMARGIN, MAKELONG(S(8), S(8)));
        SetWindowSubclass(c, inputSubProc, 2, 0);
        return c;
    };
    HWND oidEd = CreateWindowExW(WS_EX_CLIENTEDGE, L"EDIT", L"",
        WS_CHILD | WS_VISIBLE | WS_TABSTOP | ES_AUTOHSCROLL, 0, 0, 10, 10,
        hwnd, (HMENU)ED_ORDERID, GetModuleHandleW(nullptr), nullptr);
    SendMessageW(oidEd, WM_SETFONT, (WPARAM)fBody, TRUE);
    SendMessageW(oidEd, EM_SETMARGINS, EC_LEFTMARGIN | EC_RIGHTMARGIN, MAKELONG(S(8), S(8)));
    SetWindowSubclass(oidEd, inputSubProc, 2, 0);
    ed(L"BUTTON", L"Product is Live", BS_AUTOCHECKBOX | WS_TABSTOP, ED_LIVE, fBodyBold);
    ed(L"STATIC", L"Selling Price", SS_LEFT, ED_LBL_PRICE, fBodyBold);
    HWND priceEd = numEdit(ED_PRICE);
    ed(L"STATIC", L"MRP", SS_LEFT, ED_LBL_MRP, fBodyBold);
    HWND mrpEd = numEdit(ED_MRP);
    ed(L"STATIC", L"Stock", SS_LEFT, ED_LBL_STOCK, fBodyBold);
    HWND stockEd = numEdit(ED_STOCK);
    ed(L"STATIC", L"Description", SS_LEFT, ED_LBL_DESC, fBodyBold);
    HWND descEd = CreateWindowExW(WS_EX_CLIENTEDGE, L"EDIT", L"",
        WS_CHILD | WS_VISIBLE | WS_TABSTOP | ES_MULTILINE | ES_AUTOVSCROLL | WS_VSCROLL,
        0, 0, 10, 10, hwnd, (HMENU)ED_DESC, GetModuleHandleW(nullptr), nullptr);
    SendMessageW(descEd, WM_SETFONT, (WPARAM)fBody, TRUE);
    SendMessageW(descEd, EM_SETMARGINS, EC_LEFTMARGIN | EC_RIGHTMARGIN, MAKELONG(S(8), S(8)));
    SetWindowSubclass(descEd, inputSubProc, 2, 0);
    ed(L"BUTTON", existing ? L"Save Changes" : L"Add Product", BS_OWNERDRAW | WS_TABSTOP, ED_SAVE, fBodyBold);
    ed(L"BUTTON", L"Cancel", BS_OWNERDRAW | WS_TABSTOP, ED_CANCEL, fBodyBold);
    ed(L"BUTTON", L"Delete Product", BS_OWNERDRAW | WS_TABSTOP, ED_DELETE, fBodyBold);

    bool decoration = existing && existing->section == L"decoration";
    wstring preselectFolder = existing ? existing->category : g_categoryFilter;
    if (!existing && !preselectFolder.empty())
        for (auto& c : g_categories)
            if (c.name == preselectFolder) decoration = c.section == L"decoration";
    SendMessageW(GetDlgItem(hwnd, ED_RADIO_PRODUCT), BM_SETCHECK, decoration ? BST_UNCHECKED : BST_CHECKED, 0);
    SendMessageW(GetDlgItem(hwnd, ED_RADIO_DECORATION), BM_SETCHECK, decoration ? BST_CHECKED : BST_UNCHECKED, 0);
    SendMessageW(GetDlgItem(hwnd, ED_LIVE), BM_SETCHECK,
        (!existing || existing->status == L"active") ? BST_CHECKED : BST_UNCHECKED, 0);
    editorRefillFolders(hwnd, preselectFolder);
    if (existing) {
        SetWindowTextW(nameEd, existing->name.c_str());
        wstring rest;
        wstring oid = extractOrderId(existing->description, rest);
        if (oid.empty()) oid = existing->sku;
        SetWindowTextW(oidEd, oid.c_str());
        SetWindowTextW(priceEd, std::to_wstring(existing->price).c_str());
        SetWindowTextW(mrpEd, std::to_wstring(existing->mrp).c_str());
        SetWindowTextW(stockEd, std::to_wstring(existing->stock).c_str());
        SetWindowTextW(descEd, rest.c_str());
    }
    editorLayout(hwnd);
    // photo preview
    if (existing && !existing->imageData.empty()) {
        if (existing->imageData.rfind(L"data:image", 0) == 0) {
            size_t comma = existing->imageData.find(L',');
            if (comma != wstring::npos) {
                auto bytes = base64Decode(wideToUtf8(existing->imageData.substr(comma + 1)));
                editorSetPhotoBitmap(bitmapFromBytes(bytes.data(), bytes.size()));
            }
        } else {
            editorSetPhotoBitmap(nullptr, L"Loading photo...");
            auto* arg = new wstring(existing->imageData);
            HANDLE t = CreateThread(nullptr, 0, photoFetchThread, arg, 0, nullptr);
            if (t) CloseHandle(t); else delete arg;
        }
    }
    ShowWindow(hwnd, SW_SHOW);
    EnableWindow(g_main, FALSE);
    SetForegroundWindow(hwnd);
    RedrawWindow(hwnd, nullptr, nullptr, RDW_INVALIDATE | RDW_ERASE | RDW_ALLCHILDREN | RDW_UPDATENOW);
    SetFocus(nameEd);
}
static void handleEditorDone(EditorState* state) {
    std::unique_ptr<EditorState> guard(state);
#ifdef A1_DEMO_MODE
    if (state->action == 1) {
        Json j;
        if (parseJson(state->bodyUtf8, j)) {
            Product pr = productFromJson(j);
            pr.id = state->productId > 0 ? state->productId : 900 + (long long)g_products.size();
            pr.sku = orderIdOf(pr);
            bool replaced = false;
            for (auto& q : g_products) if (q.id == pr.id) { q = pr; replaced = true; }
            if (!replaced) g_products.insert(g_products.begin(), pr);
            g_thumbs.erase(pr.id);
        }
        setText(ID_STATUS, L"Demo: product saved.");
        g_tab = 1; applyTab();
    } else if (state->action == 2) {
        g_products.erase(std::remove_if(g_products.begin(), g_products.end(),
            [&](const Product& q){ return q.id == state->productId; }), g_products.end());
        setText(ID_STATUS, L"Demo: product deleted.");
        applyTab();
    }
    return;
#endif
    if (state->action == 1) {
        setBusy(true, state->productId > 0 ? L"Saving product..." : L"Adding product...");
        Job* job = new Job(); job->kind = JOB_SAVE;
        job->productId = state->productId; job->bodyUtf8 = state->bodyUtf8;
        startJob(job);
    } else if (state->action == 2) {
        setBusy(true, L"Deleting product...");
        Job* job = new Job(); job->kind = JOB_DELETE; job->productId = state->productId;
        startJob(job);
    }
}

// ------------------------------------------------------------------ create folder dialog
enum {
    FD_TITLE = 400, FD_LBL_NAME, FD_NAME, FD_LBL_SECTION,
    FD_RADIO_PRODUCT, FD_RADIO_DECORATION, FD_CREATE, FD_CANCEL, FD_ERROR
};
#define WM_FOLDER_DONE (WM_APP + 4)
struct FolderDlgState {
    HWND hwnd = nullptr, owner = nullptr;
    bool fromEditor = false, busy = false, expired = false;
    wstring name, section;
    HttpResult res;
};
static FolderDlgState* g_folderDlg = nullptr;
static DWORD WINAPI folderCreateThread(LPVOID param) {
    FolderDlgState* st = (FolderDlgState*)param;
#ifdef A1_DEMO_MODE
    st->res.status = 201;
    wstring body = L"{\"ok\":true,\"folder\":{\"id\":99,\"name\":\"" +
        jsonEscape(st->name) + L"\",\"section\":\"" + st->section + L"\"}}";
    st->res.body = wideToUtf8(body);
    PostMessageW(st->hwnd, WM_FOLDER_DONE, 0, 0);
    return 0;
#else
    wstring body = L"{\"name\":\"" + jsonEscape(st->name) +
                   L"\",\"section\":\"" + st->section + L"\"}";
    st->res = httpRequest(L"POST", L"/api/admin/folders", wideToUtf8(body), g_token);
#endif
    PostMessageW(st->hwnd, WM_FOLDER_DONE, 0, 0);
    return 0;
}
static void folderDlgSetBusy(FolderDlgState* st, bool busy) {
    st->busy = busy;
    int ids[] = { FD_CREATE, FD_CANCEL, FD_NAME, FD_RADIO_PRODUCT, FD_RADIO_DECORATION };
    for (int id : ids) EnableWindow(GetDlgItem(st->hwnd, id), !busy);
    SetWindowTextW(GetDlgItem(st->hwnd, FD_CREATE), busy ? L"Creating..." : L"Create Folder");
}
static void upsertFolder(long long id, const wstring& name, const wstring& section) {
    for (auto& c : g_categories)
        if (lowerW(c.name) == lowerW(name)) { if (id > 0) c.id = id; c.section = section; return; }
    Category c; c.id = id; c.name = name; c.section = section; c.count = 0;
    g_categories.push_back(c);
}
static LRESULT CALLBACK folderDlgProc(HWND hwnd, UINT msg, WPARAM wp, LPARAM lp) {
    FolderDlgState* st = g_folderDlg;
    switch (msg) {
        case WM_CREATE: return 0;
        case WM_ERASEBKGND: {
            RECT rc; GetClientRect(hwnd, &rc);
            FillRect((HDC)wp, &rc, g_brBg);
            return 1;
        }
        case WM_PAINT: {
            PAINTSTRUCT ps; HDC dc = BeginPaint(hwnd, &ps);
            RECT rc; GetClientRect(hwnd, &rc);
            FillRect(dc, &rc, g_brBg);
            Gdiplus::Graphics g(dc);
            g.SetSmoothingMode(Gdiplus::SmoothingModeAntiAlias);
            Gdiplus::RectF hdr(0, 0, (float)rc.right, (float)S(58));
            Gdiplus::LinearGradientBrush hb(hdr, gpCol(P().sidebarTop), gpCol(P().sidebarBottom), 20.0f);
            g.FillRectangle(&hb, hdr);
            if (g_logoBmp) {
                float sz = (float)S(42);
                Gdiplus::RectF lr((float)rc.right - S(62), (float)S(8), sz, sz);
                Gdiplus::SolidBrush wb(Gdiplus::Color(255,255,255,255));
                fillRound(g, lr, (float)S(12), wb);
                g.DrawImage(g_logoBmp, lr.X + 3, lr.Y + 3, sz - 6, sz - 6);
            }
            EndPaint(hwnd, &ps);
            return 0;
        }
        case WM_CTLCOLORBTN:
        case WM_CTLCOLORSTATIC: {
            HDC dc = (HDC)wp;
            SetBkMode(dc, TRANSPARENT);
            int id = GetDlgCtrlID((HWND)lp);
            if (id == FD_TITLE) {
                SetTextColor(dc, RGB(255,255,255));
                return (LRESULT)GetStockObject(NULL_BRUSH);
            }
            SetTextColor(dc, id == FD_ERROR ? P().red : P().text);
            return (LRESULT)g_brBg;
        }
        case WM_CTLCOLOREDIT: {
            HDC dc = (HDC)wp;
            SetBkColor(dc, P().card);
            SetTextColor(dc, P().text);
            return (LRESULT)g_brCard;
        }
        case WM_DRAWITEM: {
            auto* di = (DRAWITEMSTRUCT*)lp;
            if (di->CtlType != ODT_BUTTON) break;
            wstring text = getText(di->hwndItem);
            bool pressed = (di->itemState & ODS_SELECTED) != 0;
            bool disabled = (di->itemState & ODS_DISABLED) != 0;
            bool hover = isHover(di->hwndItem) && !disabled;
            if (di->CtlID == FD_CREATE)
                drawRoundButton(di->hDC, di->rcItem,
                    disabled ? P().border : (pressed ? P().primaryDark : P().primary),
                    RGB(255,255,255), text, fBodyBold, P().bg, false, IC_FOLDER,
                    hover, pressed, !disabled);
            else
                drawRoundButton(di->hDC, di->rcItem, pressed ? P().border : P().soft,
                    g_dark ? RGB(255,156,203) : P().primaryDark, text, fBodyBold, P().bg,
                    false, -1, hover, pressed);
            return TRUE;
        }
        case WM_FOLDER_DONE: {
            if (!st) return 0;
            folderDlgSetBusy(st, false);
            Json j;
            bool parsed = parseJson(st->res.body, j);
            const Json* folder = parsed ? j.get(L"folder") : nullptr;
            if ((st->res.status == 200 || st->res.status == 201) && parsed && j.boolean(L"ok")) {
                wstring name = folder ? folder->s(L"name", st->name) : st->name;
                wstring section = folder ? folder->s(L"section", st->section) : st->section;
                upsertFolder(folder ? folder->i(L"id") : 0, name, section);
                bool fromEditor = st->fromEditor;
                DestroyWindow(hwnd);
                if (fromEditor) editorFolderCreated(name, section);
                else { setText(ID_STATUS, L"Folder created."); refreshAll(L"Refreshing..."); }
            } else if (st->res.status == 409 && folder && st->fromEditor) {
                // Duplicate: show the server message, then select the existing folder.
                MessageBoxW(hwnd, apiErrorMessage(st->res, L"Folder already exists.").c_str(),
                            kAppTitle, MB_OK | MB_ICONWARNING);
                wstring name = folder->s(L"name", st->name);
                wstring section = folder->s(L"section", st->section);
                upsertFolder(folder->i(L"id"), name, section);
                DestroyWindow(hwnd);
                editorFolderCreated(name, section);
            } else if (st->res.status == 401) {
                st->expired = true;
                DestroyWindow(hwnd);
            } else {
                // Includes 409 duplicate from the Folders screen: show server message.
                SetWindowTextW(GetDlgItem(hwnd, FD_ERROR),
                    apiErrorMessage(st->res, L"Folder could not be created.").c_str());
                SetFocus(GetDlgItem(hwnd, FD_NAME));
                SendMessageW(GetDlgItem(hwnd, FD_NAME), EM_SETSEL, 0, -1);
            }
            return 0;
        }
        case WM_COMMAND: {
            int id = LOWORD(wp);
            if (!st) return 0;
            if (id == FD_CANCEL) { if (!st->busy) DestroyWindow(hwnd); }
            else if (id == FD_CREATE && !st->busy) {
                wstring name = trim(getText(GetDlgItem(hwnd, FD_NAME)));
                if (name.size() < 2) {
                    SetWindowTextW(GetDlgItem(hwnd, FD_ERROR), L"Folder name is required.");
                    SetFocus(GetDlgItem(hwnd, FD_NAME));
                    return 0;
                }
                SetWindowTextW(GetDlgItem(hwnd, FD_ERROR), L"");
                st->name = name;
                st->section = SendMessageW(GetDlgItem(hwnd, FD_RADIO_DECORATION),
                    BM_GETCHECK, 0, 0) == BST_CHECKED ? L"decoration" : L"product";
                folderDlgSetBusy(st, true);
                HANDLE t = CreateThread(nullptr, 0, folderCreateThread, st, 0, nullptr);
                if (t) CloseHandle(t);
                else {
                    folderDlgSetBusy(st, false);
                    SetWindowTextW(GetDlgItem(hwnd, FD_ERROR), L"Could not start the request.");
                }
            }
            return 0;
        }
        case WM_CLOSE:
            if (st && st->busy) return 0;
            DestroyWindow(hwnd);
            return 0;
        case WM_DESTROY: {
            FolderDlgState* state = g_folderDlg;
            g_folderDlg = nullptr;
            if (state) {
                if (state->owner) {
                    EnableWindow(state->owner, TRUE);
                    SetForegroundWindow(state->owner);
                }
                bool expired = state->expired, fromEditor = state->fromEditor;
                delete state;
                if (expired) {
                    if (fromEditor)
                        MessageBoxW(g_main, L"Session expired. Please close the editor and sign in again.",
                                    kAppTitle, MB_OK | MB_ICONWARNING);
                    else sessionExpired();
                }
            }
            return 0;
        }
    }
    return DefWindowProcW(hwnd, msg, wp, lp);
}
static void openFolderDialog(HWND owner, bool fromEditor, const wstring& defaultSection) {
    if (g_folderDlg && g_folderDlg->hwnd) { SetForegroundWindow(g_folderDlg->hwnd); return; }
    auto* st = new FolderDlgState();
    st->owner = owner;
    st->fromEditor = fromEditor;
    g_folderDlg = st;
    int w = S(460), h = S(392);
    RECT orc; GetWindowRect(owner, &orc);
    int x = orc.left + ((orc.right - orc.left) - w) / 2;
    int y = orc.top + std::max(0, (int)(((orc.bottom - orc.top) - h) / 2));
    HWND hwnd = CreateWindowExW(0, L"A1FolderDlg", L"Create New Folder",
        WS_OVERLAPPED | WS_CAPTION | WS_SYSMENU, x, y, w, h,
        owner, nullptr, GetModuleHandleW(nullptr), nullptr);
    st->hwnd = hwnd;
    auto fd = [&](const wchar_t* cls, const wchar_t* text, DWORD style, int id, HFONT font,
                  int cx, int cy, int cw2, int ch) {
        HWND c = CreateWindowExW(0, cls, text, WS_CHILD | WS_VISIBLE | WS_CLIPSIBLINGS | style,
            S(cx), S(cy), S(cw2), S(ch), hwnd, (HMENU)(INT_PTR)id,
            GetModuleHandleW(nullptr), nullptr);
        if (font) SendMessageW(c, WM_SETFONT, (WPARAM)font, TRUE);
        if (wcscmp(cls, L"BUTTON") == 0 && (style & BS_OWNERDRAW))
            SetWindowSubclass(c, hoverSubProc, 1, 0);
        return c;
    };
    fd(L"STATIC", L"Create New Folder", SS_LEFT, FD_TITLE, fHeading, 28, 22, 404, 34);
    fd(L"STATIC", L"Folder Name", SS_LEFT, FD_LBL_NAME, fBodyBold, 28, 70, 404, 20);
    HWND nameEd = CreateWindowExW(WS_EX_CLIENTEDGE, L"EDIT", L"",
        WS_CHILD | WS_VISIBLE | WS_TABSTOP | ES_AUTOHSCROLL, S(28), S(94), S(404), S(36),
        hwnd, (HMENU)FD_NAME, GetModuleHandleW(nullptr), nullptr);
    SendMessageW(nameEd, WM_SETFONT, (WPARAM)fBody, TRUE);
    SendMessageW(nameEd, EM_SETMARGINS, EC_LEFTMARGIN | EC_RIGHTMARGIN, MAKELONG(S(8), S(8)));
    SetWindowSubclass(nameEd, inputSubProc, 2, 0);
    SendMessageW(nameEd, EM_SETCUEBANNER, TRUE, (LPARAM)L"e.g. Bags");
    SendMessageW(nameEd, EM_SETLIMITTEXT, 60, 0);
    fd(L"STATIC", L"Section - where should this folder appear?", SS_LEFT, FD_LBL_SECTION,
       fBodyBold, 28, 146, 404, 20);
    fd(L"BUTTON", L"Products", BS_AUTORADIOBUTTON | WS_GROUP | WS_TABSTOP,
       FD_RADIO_PRODUCT, fBodyBold, 28, 170, 196, 30);
    fd(L"BUTTON", L"Decoration", BS_AUTORADIOBUTTON | WS_TABSTOP,
       FD_RADIO_DECORATION, fBodyBold, 236, 170, 196, 30);
    bool decoration = defaultSection == L"decoration";
    SendMessageW(GetDlgItem(hwnd, FD_RADIO_PRODUCT), BM_SETCHECK,
                 decoration ? BST_UNCHECKED : BST_CHECKED, 0);
    SendMessageW(GetDlgItem(hwnd, FD_RADIO_DECORATION), BM_SETCHECK,
                 decoration ? BST_CHECKED : BST_UNCHECKED, 0);
    fd(L"STATIC", L"", SS_LEFT, FD_ERROR, fBodyBold, 28, 210, 404, 44);
    fd(L"BUTTON", L"Create Folder", BS_OWNERDRAW | WS_TABSTOP, FD_CREATE, fBodyBold,
       28, 268, 196, 48);
    fd(L"BUTTON", L"Cancel", BS_OWNERDRAW | WS_TABSTOP, FD_CANCEL, fBodyBold,
       236, 268, 196, 48);
    ShowWindow(hwnd, SW_SHOW);
    EnableWindow(owner, FALSE);
    SetForegroundWindow(hwnd);
    RedrawWindow(hwnd, nullptr, nullptr, RDW_INVALIDATE | RDW_ERASE | RDW_ALLCHILDREN | RDW_UPDATENOW);
    SetFocus(nameEd);
}

// ------------------------------------------------------------------ main window
static void doLogin() {
    wstring id = trim(getText(ctl(ID_LOGIN_USER)));
    wstring pass = getText(ctl(ID_LOGIN_PASS));
    if (id.empty() || pass.empty()) {
        setText(ID_LOGIN_ERROR, L"Enter username and password.");
        return;
    }
    setText(ID_LOGIN_ERROR, L"");
#ifdef A1_DEMO_MODE
    (void)pass;
    loadDemoData();
    SetWindowTextW(ctl(ID_LOGIN_PASS), L"");
    showMain();
    setText(ID_STATUS, L"Demo data (test build)");
    return;
#endif
    setBusy(true, L"Signing in...");
    Job* job = new Job();
    job->kind = JOB_LOGIN; job->identifier = id; job->password = pass;
    job->remember = SendMessageW(ctl(ID_LOGIN_REMEMBER), BM_GETCHECK, 0, 0) == BST_CHECKED;
    startJob(job);
}
static void doSignOut() {
    if (MessageBoxW(g_main, L"Are you sure you want to sign out of the admin panel?",
                    L"Sign out?", MB_YESNO | MB_ICONQUESTION | MB_DEFBUTTON2) != IDYES) return;
    wstring token = g_token;
    g_token.clear();
    saveRemembered(L"", L"");
    g_products.clear(); g_categories.clear(); g_customers.clear();
    g_hasStats = false; g_categoryFilter.clear(); g_sectionFilter = 0;
    g_stockFilter = 0; g_monthlyPeriod = 0; g_monthlyLogins.clear();
    g_isDeveloper = false; g_userName.clear(); g_username.clear(); g_accountType.clear();
    SetWindowTextW(ctl(ID_SET_PASS_CUR), L"");
    SetWindowTextW(ctl(ID_SET_PASS_NEW), L"");
    SetWindowTextW(ctl(ID_SET_PASS_CONFIRM), L"");
    setText(ID_SET_PASS_MSG, L"");
    SendMessageW(ctl(ID_PROD_SEARCH), WM_SETTEXT, 0, (LPARAM)L"");
    SendMessageW(ctl(ID_PROD_SECTION), CB_SETCURSEL, 0, 0);
    showLogin();
    setText(ID_LOGIN_ERROR, L"You have been signed out.");
#ifdef A1_DEMO_MODE
    (void)token;
    return;
#endif
    // best-effort server logout in background
    struct Arg { wstring token; };
    auto* arg = new Arg{ token };
    HANDLE t = CreateThread(nullptr, 0, [](LPVOID p) -> DWORD {
        std::unique_ptr<Arg> a((Arg*)p);
        httpRequest(L"POST", L"/api/auth/logout", "{}", a->token);
        return 0;
    }, arg, 0, nullptr);
    if (t) CloseHandle(t); else delete arg;
}
static const Product* selectedProduct() {
    long long id = gridSelectedId(ID_PROD_LIST);
    if (id < 0) return nullptr;
    for (auto& pr : g_products) if (pr.id == id) return &pr;
    return nullptr;
}
static void createControls(HWND hwnd) {
    // ---- login (split hero + form card; panels are click-through, inputs on top)
    mk(hwnd, L"A1Panel", L"", 0, ID_LOGIN_HERO, nullptr);
    if (PanelData* pd = panelData(ID_LOGIN_HERO)) pd->kind = PK_LOGIN_HERO;
    mk(hwnd, L"A1Panel", L"", 0, ID_LOGIN_CARD, nullptr);
    if (PanelData* pd = panelData(ID_LOGIN_CARD)) pd->kind = PK_LOGIN_CARD;
    mkStatic(hwnd, L"Welcome back", ID_LOGIN_TITLE, fTitle);
    mkStatic(hwnd, L"Sign in to manage your A1 Decoration store.", ID_LOGIN_SUB, fBody);
    mkStatic(hwnd, L"Username", ID_LOGIN_LBL_USER, fBodyBold);
    mkEdit(hwnd, ID_LOGIN_USER);
    mkStatic(hwnd, L"Password", ID_LOGIN_LBL_PASS, fBodyBold);
    mkEdit(hwnd, ID_LOGIN_PASS, ES_PASSWORD);
    mkButton(hwnd, L"Show", ID_LOGIN_SHOW); // eye toggle button
    mk(hwnd, L"BUTTON", L"Remember me on this PC", BS_AUTOCHECKBOX | WS_TABSTOP, ID_LOGIN_REMEMBER, fBody);
    mkStatic(hwnd, L"", ID_LOGIN_ERROR, fBodyBold);
    mkButton(hwnd, L"Sign In", ID_LOGIN_BTN);
    mkStatic(hwnd, L"Secure admin access  \u00B7  a1decor.pages.dev", ID_LOGIN_FOOTER, fSmall, SS_CENTER);
    SendMessageW(ctl(ID_LOGIN_USER), EM_SETCUEBANNER, TRUE, (LPARAM)L"Admin username");
    SendMessageW(ctl(ID_LOGIN_PASS), EM_SETCUEBANNER, TRUE, (LPARAM)L"Password");
    // ---- sidebar nav
    mkButton(hwnd, L"Dashboard", ID_NAV_DASH);
    mkButton(hwnd, L"Products", ID_NAV_PRODUCTS);
    mkButton(hwnd, L"Folders", ID_NAV_FOLDERS);
    mkButton(hwnd, L"Customers", ID_NAV_CUSTOMERS);
    mkButton(hwnd, L"Settings", ID_NAV_SETTINGS);
    mkButton(hwnd, L"Sign Out", ID_SIGNOUT);
    mkButton(hwnd, L"Refresh", ID_REFRESH);
    mkStatic(hwnd, L"", ID_STATUS, fSmall);
    // ---- dashboard
    mk(hwnd, L"A1Panel", L"", 0, ID_DASH_HERO, nullptr);
    if (PanelData* pd = panelData(ID_DASH_HERO)) pd->kind = PK_HERO;
    mkStatic(hwnd, L"Store Dashboard", ID_DASH_HEADING, fHeading);
    mkStatic(hwnd, L"", ID_DASH_SUB, fBody);
    mkStatic(hwnd, L"", ID_DASH_WARN, fBodyBold);
    int statIds[] = { ID_STAT_0, ID_STAT_1, ID_STAT_2, ID_STAT_3, ID_STAT_4, ID_STAT_5 };
    for (int id : statIds) mk(hwnd, L"A1Panel", L"", 0, id, nullptr);
    mkStatic(hwnd, L"Choose Section", ID_DASH_CHOOSE_LABEL, fCardTitle);
    mkButton(hwnd, L"Products", ID_DASH_SECTION_PRODUCTS);
    mkButton(hwnd, L"Decoration", ID_DASH_SECTION_DECORATION);
    mkButton(hwnd, L"Low Stock", ID_DASH_LOW);
    mkButton(hwnd, L"Out of Stock", ID_DASH_OUT);
    mkButton(hwnd, L"Add New Product", ID_DASH_ADD);
    mkStatic(hwnd, L"Recent Products", ID_DASH_RECENT_LABEL, fCardTitle);
    // ---- products
    mkStatic(hwnd, L"All Products", ID_PROD_HEADING, fHeading);
    mkStatic(hwnd, L"", ID_PROD_SUB, fBody);
    mkEdit(hwnd, ID_PROD_SEARCH);
    SendMessageW(ctl(ID_PROD_SEARCH), EM_SETCUEBANNER, TRUE, (LPARAM)L"Search name, category or Order ID");
    HWND section = mkCombo(hwnd, ID_PROD_SECTION);
    SendMessageW(section, CB_ADDSTRING, 0, (LPARAM)L"All Sections");
    SendMessageW(section, CB_ADDSTRING, 0, (LPARAM)L"Products");
    SendMessageW(section, CB_ADDSTRING, 0, (LPARAM)L"Decoration");
    SendMessageW(section, CB_SETCURSEL, 0, 0);
    HWND cat = mkCombo(hwnd, ID_PROD_CATEGORY);
    SendMessageW(cat, CB_ADDSTRING, 0, (LPARAM)L"All Categories");
    SendMessageW(cat, CB_SETCURSEL, 0, 0);
    HWND sort = mkCombo(hwnd, ID_PROD_SORT);
    SendMessageW(sort, CB_ADDSTRING, 0, (LPARAM)L"Sort: Default");
    SendMessageW(sort, CB_ADDSTRING, 0, (LPARAM)L"Sort: Name A-Z");
    SendMessageW(sort, CB_ADDSTRING, 0, (LPARAM)L"Sort: Price Low-High");
    SendMessageW(sort, CB_ADDSTRING, 0, (LPARAM)L"Sort: Price High-Low");
    SendMessageW(sort, CB_ADDSTRING, 0, (LPARAM)L"Sort: Stock Low First");
    SendMessageW(sort, CB_SETCURSEL, 0, 0);
    mkButton(hwnd, L"Add New Product", ID_PROD_ADD);
    mkButton(hwnd, L"Edit Product", ID_PROD_EDIT);
    mkButton(hwnd, L"Delete", ID_PROD_DELETE);
    mkStatic(hwnd, L"", ID_PROD_COUNT, fBody);
    mkButton(hwnd, L"Show All Products", ID_PROD_STOCK_CLEAR);
    // ---- folders / customers
    mkStatic(hwnd, L"Category Folders", ID_FOLDER_HEADING, fHeading);
    mkStatic(hwnd, L"Select a folder card, or double-click it to manage only the products inside.",
             ID_FOLDER_SUB, fBody);
    mkButton(hwnd, L"Add New Folder", ID_FOLDER_ADD);
    mkButton(hwnd, L"Delete Folder", ID_FOLDER_DELETE);
    mkStatic(hwnd, L"Customers", ID_CUST_HEADING, fHeading);
    mkStatic(hwnd, L"", ID_CUST_SUB, fBody);
    mkButton(hwnd, L"WhatsApp Customer", ID_CUST_WHATSAPP);
    mk(hwnd, L"A1Panel", L"", 0, ID_CUST_MONTH_CARD, nullptr);
    mkStatic(hwnd, L"Monthly Logins", ID_CUST_MONTH_TITLE, fCardTitle);
    mkStatic(hwnd, L"Owner and Developer sign-ins for the selected month.", ID_CUST_MONTH_SUB, fBody);
    mkButton(hwnd, L"This Month", ID_CUST_MONTH_THIS);
    mkButton(hwnd, L"Previous Month", ID_CUST_MONTH_PREV);
    mkStatic(hwnd, L"", ID_CUST_MONTH_HEADING, fHeading);
    mkStatic(hwnd, L"", ID_CUST_MONTH_DETAILS, fBody);
    // ---- settings
    mkStatic(hwnd, L"Settings", ID_SET_HEADING, fHeading);
    mk(hwnd, L"A1Panel", L"", 0, ID_SET_CARD, nullptr);
    mk(hwnd, L"A1Panel", L"", 0, ID_SET_APP_CARD, nullptr);
    mkStatic(hwnd, L"", ID_SET_NAME, fHeading);
    mkStatic(hwnd, L"", ID_SET_TYPE, fBody);
    mkStatic(hwnd, L"", ID_SET_DETAILS, fBody);
    mkStatic(hwnd, L"Dark Mode", ID_SET_LBL_DARK, fBodyBold);
    mkButton(hwnd, L"Off", ID_SET_DARK); // toggle switch button
    mkButton(hwnd, L"Open Live Store", ID_SET_STORE);
    mkButton(hwnd, L"Refresh Data", ID_SET_REFRESH);
    mkButton(hwnd, L"Sign Out", ID_SET_SIGNOUT);
    mk(hwnd, L"A1Panel", L"", 0, ID_SET_PASS_CARD, nullptr);
    mkStatic(hwnd, L"Change Password", ID_SET_PASS_TITLE, fCardTitle);
    mkStatic(hwnd, L"Owner can change their own password here.", ID_SET_PASS_SUB, fBody);
    mkStatic(hwnd, L"Current Password", ID_SET_PASS_LBL_CUR, fBodyBold);
    mkEdit(hwnd, ID_SET_PASS_CUR, ES_PASSWORD);
    mkStatic(hwnd, L"New Password (at least 6 characters)", ID_SET_PASS_LBL_NEW, fBodyBold);
    mkEdit(hwnd, ID_SET_PASS_NEW, ES_PASSWORD);
    mkStatic(hwnd, L"Confirm New Password", ID_SET_PASS_LBL_CONFIRM, fBodyBold);
    mkEdit(hwnd, ID_SET_PASS_CONFIRM, ES_PASSWORD);
    mkButton(hwnd, L"Show", ID_SET_PASS_EYE);
    mkStatic(hwnd, L"", ID_SET_PASS_MSG, fBodyBold);
    mkButton(hwnd, L"Change Password", ID_SET_PASS_BTN);
    mkStatic(hwnd, L"", ID_SET_VERSION, fSmall);
    setText(ID_SET_VERSION, kVersionText);
    // ---- card grids (replace the old plain tables)
    auto makeGrid = [&](int id, int mode) {
        HWND h = CreateWindowExW(0, L"A1Grid", L"",
            WS_CHILD | WS_CLIPSIBLINGS | WS_TABSTOP | WS_VSCROLL, 0, 0, 10, 10,
            hwnd, (HMENU)(INT_PTR)id, GetModuleHandleW(nullptr), nullptr);
        if (GridData* d = gridData(h)) d->mode = mode;
        return h;
    };
    makeGrid(ID_DASH_LIST, 1);
    makeGrid(ID_PROD_LIST, 0);
    makeGrid(ID_FOLDER_LIST, 2);
    makeGrid(ID_CUST_LIST, 3);
}
static void applyThemeToControls() {
    rebuildBrushes();
    InvalidateRect(g_main, nullptr, FALSE);
    EnumChildWindows(g_main, [](HWND child, LPARAM) -> BOOL {
        InvalidateRect(child, nullptr, FALSE);
        return TRUE;
    }, 0);
}
static LRESULT CALLBACK mainProc(HWND hwnd, UINT msg, WPARAM wp, LPARAM lp) {
    switch (msg) {
        case WM_CREATE:
            g_main = hwnd;
            createControls(hwnd);
            return 0;
        case WM_SIZE:
            if (g_main) layout();
            return 0;
        case WM_GETMINMAXINFO: {
            auto* mmi = (MINMAXINFO*)lp;
            mmi->ptMinTrackSize.x = S(980);
            mmi->ptMinTrackSize.y = S(660);
            return 0;
        }
        case WM_DPICHANGED: {
            g_scale = HIWORD(wp) / 96.0;
            rebuildFonts();
            EnumChildWindows(hwnd, [](HWND child, LPARAM) -> BOOL {
                // keep bold-ish controls bold by id ranges is overkill; body font for all,
                // headings restored below
                SendMessageW(child, WM_SETFONT, (WPARAM)fBody, TRUE);
                return TRUE;
            }, 0);
            int headings[] = { ID_DASH_HEADING, ID_PROD_HEADING, ID_FOLDER_HEADING,
                               ID_CUST_HEADING, ID_SET_HEADING, ID_SET_NAME };
            for (int id : headings) SendMessageW(ctl(id), WM_SETFONT, (WPARAM)fHeading, TRUE);
            SendMessageW(ctl(ID_LOGIN_TITLE), WM_SETFONT, (WPARAM)fTitle, TRUE);
            RECT* r = (RECT*)lp;
            SetWindowPos(hwnd, nullptr, r->left, r->top, r->right - r->left, r->bottom - r->top,
                         SWP_NOZORDER | SWP_NOACTIVATE);
            layout();
            return 0;
        }
        case WM_ERASEBKGND: return 1;
        case WM_PAINT: {
            PAINTSTRUCT ps; HDC dc = BeginPaint(hwnd, &ps);
            paintMain(hwnd, dc);
            EndPaint(hwnd, &ps);
            return 0;
        }
        case WM_CTLCOLORBTN:
        case WM_CTLCOLORSTATIC: {
            HDC dc = (HDC)wp;
            int id = GetDlgCtrlID((HWND)lp);
            SetBkMode(dc, TRANSPARENT);
            COLORREF color = P().text;
            if (id == ID_LOGIN_ERROR || id == ID_DASH_WARN) color = P().red;
            else if (id == ID_SET_PASS_MSG) color = g_passMsgOk ? P().green : P().red;
            else if (id == ID_CUST_MONTH_HEADING) color = g_dark ? RGB(255,156,203) : P().primaryDark;
            else if (id == ID_DASH_SUB || id == ID_FOLDER_SUB || id == ID_CUST_SUB ||
                     id == ID_STATUS || id == ID_LOGIN_SUB || id == ID_LOGIN_FOOTER ||
                     id == ID_PROD_COUNT || id == ID_PROD_SUB || id == ID_SET_TYPE ||
                     id == ID_SET_VERSION || id == ID_CUST_MONTH_SUB || id == ID_SET_PASS_SUB)
                color = P().muted;
            SetTextColor(dc, color);
            // login/settings card children sit on card color
            bool onCard = id == ID_LOGIN_TITLE || id == ID_LOGIN_SUB ||
                     id == ID_LOGIN_LBL_USER || id == ID_LOGIN_LBL_PASS ||
                     id == ID_LOGIN_ERROR || id == ID_LOGIN_FOOTER ||
                     id == ID_LOGIN_SHOW || id == ID_LOGIN_REMEMBER ||
                     id == ID_SET_NAME || id == ID_SET_TYPE ||
                     id == ID_SET_DETAILS || id == ID_SET_LBL_DARK || id == ID_SET_DARK ||
                     id == ID_CUST_MONTH_TITLE || id == ID_CUST_MONTH_SUB ||
                     id == ID_CUST_MONTH_HEADING || id == ID_CUST_MONTH_DETAILS ||
                     id == ID_SET_PASS_TITLE || id == ID_SET_PASS_SUB ||
                     id == ID_SET_PASS_LBL_CUR || id == ID_SET_PASS_LBL_NEW ||
                     id == ID_SET_PASS_LBL_CONFIRM || id == ID_SET_PASS_MSG;
            return (LRESULT)(onCard ? g_brCard : g_brBg);
        }
        case WM_CTLCOLOREDIT:
        case WM_CTLCOLORLISTBOX: {
            HDC dc = (HDC)wp;
            SetBkColor(dc, P().card);
            SetTextColor(dc, P().text);
            return (LRESULT)g_brCard;
        }
        case WM_DRAWITEM: {
            auto* di = (DRAWITEMSTRUCT*)lp;
            if (di->CtlType != ODT_BUTTON) break;
            int id = di->CtlID;
            wstring text = getText(di->hwndItem);
            bool pressed = (di->itemState & ODS_SELECTED) != 0;
            bool disabled = (di->itemState & ODS_DISABLED) != 0;
            bool hover = isHover(di->hwndItem) && !disabled;
            RECT rc = di->rcItem;
            auto sidebarCorner = [&]() {
                RECT wr; GetWindowRect(di->hwndItem, &wr);
                POINT pt{ wr.left, wr.top }; ScreenToClient(hwnd, &pt);
                RECT client; GetClientRect(hwnd, &client);
                double t = client.bottom ? (double)(pt.y + (wr.bottom - wr.top) / 2) / client.bottom : 0;
                return lerpColor(P().sidebarTop, P().sidebarBottom, t);
            };
            if (isNavId(id)) {
                bool active = navTabForId(id) == g_tab;
                COLORREF corner = sidebarCorner();
                HBRUSH bg = CreateSolidBrush(corner); FillRect(di->hDC, &rc, bg); DeleteObject(bg);
                Gdiplus::Graphics g(di->hDC);
                g.SetSmoothingMode(Gdiplus::SmoothingModeAntiAlias);
                g.SetTextRenderingHint(Gdiplus::TextRenderingHintClearTypeGridFit);
                Gdiplus::RectF r((float)rc.left + 1, (float)rc.top + 1,
                                 (float)(rc.right - rc.left) - 2, (float)(rc.bottom - rc.top) - 2);
                if (active) {
                    Gdiplus::SolidBrush wb(Gdiplus::Color(255,255,255,255));
                    fillRound(g, r, r.Height / 2, wb);
                } else if (hover || pressed) {
                    Gdiplus::SolidBrush hb(Gdiplus::Color(pressed ? 90 : 56, 255, 255, 255));
                    fillRound(g, r, r.Height / 2, hb);
                }
                COLORREF tc = active ? P().primaryDark : RGB(255,255,255);
                drawIcon(g, navIconForId(id),
                         Gdiplus::RectF(r.X + S(20), r.Y + (r.Height - S(22)) / 2, (float)S(22), (float)S(22)),
                         gpCol(tc), 2.1f);
                gpText(g, text, 13, true,
                       Gdiplus::RectF(r.X + S(56), r.Y, r.Width - S(64), r.Height), gpCol(tc));
                if ((di->itemState & ODS_FOCUS) && !active)
                    strokeRound(g, r, r.Height / 2, Gdiplus::Color(160,255,255,255), 1.6f);
                return TRUE;
            }
            if (id == ID_SIGNOUT) {
                drawRoundButton(di->hDC, rc, RGB(255,255,255), P().primaryDark, text,
                                fBodyBold, sidebarCorner(), false, IC_LOGOUT, hover, pressed);
                return TRUE;
            }
            bool onCard = id == ID_LOGIN_BTN || id == ID_LOGIN_SHOW || id == ID_CUST_MONTH_THIS ||
                          id == ID_CUST_MONTH_PREV || id == ID_SET_PASS_BTN || id == ID_SET_PASS_EYE ||
                          id == ID_SET_DARK;
            COLORREF corner = onCard ? P().card : P().bg;
            if (id == ID_DASH_SECTION_PRODUCTS || id == ID_DASH_SECTION_DECORATION) {
                bool deco = id == ID_DASH_SECTION_DECORATION;
                long long count = deco ? stDecoration
                    : (g_hasStats ? stProductItems : (long long)g_products.size() - stDecoration);
                HBRUSH bg = CreateSolidBrush(P().bg); FillRect(di->hDC, &rc, bg); DeleteObject(bg);
                Gdiplus::Graphics g(di->hDC);
                g.SetSmoothingMode(Gdiplus::SmoothingModeAntiAlias);
                g.SetTextRenderingHint(Gdiplus::TextRenderingHintClearTypeGridFit);
                Gdiplus::RectF r((float)rc.left + S(2), (float)rc.top + S(2),
                                 (float)(rc.right - rc.left) - S(4), (float)(rc.bottom - rc.top) - S(4));
                cardShadow(g, r, r.Height / 2);
                if (deco) gradFill(g, r, r.Height / 2, P().primary, P().primaryDark, 20.0f);
                else {
                    Gdiplus::SolidBrush cb(gpCol(P().card)); fillRound(g, r, r.Height / 2, cb);
                    strokeRound(g, r, r.Height / 2,
                                gpCol(hover ? P().primary : P().border), hover ? 2.0f : 1.2f);
                }
                COLORREF tc = deco ? RGB(255,255,255) : P().text;
                COLORREF mc = deco ? RGB(255,225,242) : P().muted;
                Gdiplus::RectF ir(r.X + S(18), r.Y + (r.Height - S(42)) / 2, (float)S(42), (float)S(42));
                Gdiplus::SolidBrush ib(deco ? Gdiplus::Color(56,255,255,255)
                                            : gpCol(lerpColor(P().primary, RGB(255,255,255), 0.84)));
                fillRound(g, ir, (float)S(21), ib);
                drawIcon(g, deco ? IC_HEART : IC_BOX,
                         Gdiplus::RectF(ir.X + S(10), ir.Y + S(10), (float)S(22), (float)S(22)),
                         gpCol(deco ? RGB(255,255,255) : P().primaryDark), 2.1f);
                gpText(g, deco ? L"Decoration" : L"Products", 15, true,
                       Gdiplus::RectF(r.X + S(74), r.Y + S(10), r.Width - S(150), (float)S(26)), gpCol(tc));
                gpText(g, std::to_wstring(count) + L" items  \u00B7  tap to open", 11.5f, false,
                       Gdiplus::RectF(r.X + S(74), r.Y + S(36), r.Width - S(150), (float)S(20)), gpCol(mc));
                gpText(g, L"\u203A", 22, true,
                       Gdiplus::RectF(r.X + r.Width - S(48), r.Y, (float)S(32), r.Height),
                       gpCol(mc), Gdiplus::StringAlignmentCenter);
                return TRUE;
            }
            if (id == ID_DASH_LOW || id == ID_DASH_OUT) {
                bool low = id == ID_DASH_LOW;
                long long count = low ? g_lowCount : g_outCount;
                HBRUSH bg = CreateSolidBrush(P().bg); FillRect(di->hDC, &rc, bg); DeleteObject(bg);
                Gdiplus::Graphics g(di->hDC);
                g.SetSmoothingMode(Gdiplus::SmoothingModeAntiAlias);
                g.SetTextRenderingHint(Gdiplus::TextRenderingHintClearTypeGridFit);
                Gdiplus::RectF r((float)rc.left + S(2), (float)rc.top + S(2),
                                 (float)(rc.right - rc.left) - S(4), (float)(rc.bottom - rc.top) - S(4));
                cardShadow(g, r, (float)S(20));
                COLORREF fill = low ? (g_dark ? RGB(74,48,16) : RGB(255,246,230))
                                    : (g_dark ? RGB(74,22,22) : RGB(255,238,238));
                COLORREF tc = low ? (g_dark ? RGB(255,190,90) : RGB(176,92,0))
                                  : (g_dark ? RGB(255,140,130) : P().red);
                Gdiplus::SolidBrush cb(gpCol(fill)); fillRound(g, r, (float)S(20), cb);
                strokeRound(g, r, (float)S(20),
                            gpCol(hover ? tc : lerpColor(tc, RGB(255,255,255), 0.55)), hover ? 2.0f : 1.2f);
                drawIcon(g, IC_WARN,
                         Gdiplus::RectF(r.X + S(18), r.Y + (r.Height - S(30)) / 2, (float)S(30), (float)S(30)),
                         gpCol(tc), 2.2f);
                gpText(g, std::to_wstring(count), 21, true,
                       Gdiplus::RectF(r.X + S(62), r.Y + S(6), (float)S(80), (float)S(32)), gpCol(tc));
                gpText(g, low ? L"Low Stock (1-5 left) \u2014 tap to view"
                              : L"Out of Stock \u2014 tap to view", 12, true,
                       Gdiplus::RectF(r.X + S(62), r.Y + S(36), r.Width - S(78), (float)S(20)), gpCol(tc));
                return TRUE;
            }
            if (id == ID_LOGIN_SHOW || id == ID_SET_PASS_EYE) {
                bool showing = id == ID_LOGIN_SHOW ? g_showLoginPass : g_showSetPass;
                drawRoundButton(di->hDC, rc, P().soft,
                                g_dark ? RGB(255,156,203) : P().primaryDark,
                                showing ? L"Hide" : L"Show", fBodyBold, corner, true,
                                showing ? IC_EYE_OFF : IC_EYE, hover, pressed);
                return TRUE;
            }
            if (id == ID_SET_DARK) {
                HBRUSH bg = CreateSolidBrush(P().card); FillRect(di->hDC, &rc, bg); DeleteObject(bg);
                Gdiplus::Graphics g(di->hDC);
                g.SetSmoothingMode(Gdiplus::SmoothingModeAntiAlias);
                g.SetTextRenderingHint(Gdiplus::TextRenderingHintClearTypeGridFit);
                Gdiplus::RectF track((float)rc.left + S(2), (float)rc.top + S(6),
                                     (float)S(58), (float)(rc.bottom - rc.top) - S(12));
                if (g_dark) gradFill(g, track, track.Height / 2, P().primary, P().primaryDark, 20.0f);
                else {
                    Gdiplus::SolidBrush tb(gpCol(P().soft)); fillRound(g, track, track.Height / 2, tb);
                    strokeRound(g, track, track.Height / 2, gpCol(P().border), 1.2f);
                }
                float knob = track.Height - S(6);
                float kx = g_dark ? track.X + track.Width - knob - S(3) : track.X + S(3);
                Gdiplus::SolidBrush kb(Gdiplus::Color(255,255,255,255));
                g.FillEllipse(&kb, kx, track.Y + S(3), knob, knob);
                drawIcon(g, IC_MOON, Gdiplus::RectF(kx + knob * 0.24f, track.Y + S(3) + knob * 0.24f,
                                                    knob * 0.52f, knob * 0.52f),
                         gpCol(P().primaryDark), 1.8f);
                gpText(g, g_dark ? L"On" : L"Off", 12.5f, true,
                       Gdiplus::RectF(track.X + track.Width + S(10), (float)rc.top,
                                      (float)(rc.right - rc.left) - track.Width - S(14),
                                      (float)(rc.bottom - rc.top)),
                       gpCol(P().text));
                return TRUE;
            }
            if (id == ID_CUST_MONTH_THIS || id == ID_CUST_MONTH_PREV) {
                bool active = (id == ID_CUST_MONTH_THIS) == (g_monthlyPeriod == 0);
                if (active)
                    drawRoundButton(di->hDC, rc, pressed ? P().primaryDark : P().primary,
                                    RGB(255,255,255), text, fBodyBold, corner, false, -1,
                                    hover, pressed, true);
                else
                    drawRoundButton(di->hDC, rc, pressed ? P().border : P().soft,
                                    g_dark ? RGB(255,156,203) : P().primaryDark, text,
                                    fBodyBold, corner, false, -1, hover, pressed);
                return TRUE;
            }
            int icon = -1;
            if (id == ID_REFRESH || id == ID_SET_REFRESH) icon = IC_REFRESH;
            else if (id == ID_DASH_ADD || id == ID_PROD_ADD || id == ID_FOLDER_ADD) icon = IC_PLUS;
            else if (id == ID_PROD_EDIT) icon = IC_PENCIL;
            else if (id == ID_PROD_DELETE || id == ID_FOLDER_DELETE) icon = IC_TRASH;
            else if (id == ID_SET_STORE) icon = IC_STORE;
            else if (id == ID_CUST_WHATSAPP) icon = IC_PHONE;
            else if (id == ID_SET_SIGNOUT) icon = IC_LOGOUT;
            else if (id == ID_SET_PASS_BTN) icon = IC_LOCK;
            else if (id == ID_LOGIN_BTN) icon = IC_CHECK;
            if (id == ID_LOGIN_BTN || id == ID_DASH_ADD || id == ID_PROD_ADD ||
                id == ID_FOLDER_ADD || id == ID_SET_PASS_BTN || id == ID_CUST_WHATSAPP)
                drawRoundButton(di->hDC, rc,
                    disabled ? P().border : (pressed ? P().primaryDark : P().primary),
                    RGB(255,255,255), text, fBodyBold,
                    id == ID_DASH_ADD ? P().primaryDark : corner,
                    false, icon, hover, pressed, !disabled);
            else if (id == ID_PROD_DELETE || id == ID_FOLDER_DELETE)
                drawRoundButton(di->hDC, rc, P().card, disabled ? P().muted : P().red,
                                text, fBodyBold, corner, true, icon, hover, pressed);
            else
                drawRoundButton(di->hDC, rc,
                    disabled ? P().soft : (pressed ? P().border : P().soft),
                    disabled ? P().muted : (g_dark ? RGB(255,156,203) : P().primaryDark),
                    text, fBodyBold, corner, false, icon, hover, pressed);
            return TRUE;
        }
        case WM_GRID_SELECT: {
            if (wp == ID_PROD_LIST) {
                bool hasSel = gridSelectedId(ID_PROD_LIST) >= 0;
                EnableWindow(ctl(ID_PROD_EDIT), hasSel && !g_busy);
                EnableWindow(ctl(ID_PROD_DELETE), hasSel && !g_busy);
            } else if (wp == ID_FOLDER_LIST) {
                EnableWindow(ctl(ID_FOLDER_DELETE),
                             gridSelectedIndex(ID_FOLDER_LIST) >= 0 && !g_busy);
            }
            return 0;
        }
        case WM_GRID_EDIT: {
            if (const Product* pr = productById((long long)lp)) {
                Product copy = *pr;
                openEditor(&copy);
            }
            return 0;
        }
        case WM_GRID_DELETE: {
            if (const Product* pr = productById((long long)lp)) {
                wstring text = L"Are you sure you want to delete \"" + pr->name +
                               L"\"? This cannot be undone.";
                if (MessageBoxW(hwnd, text.c_str(), L"Delete product?",
                                MB_YESNO | MB_ICONWARNING | MB_DEFBUTTON2) == IDYES) {
#ifdef A1_DEMO_MODE
                    g_products.erase(std::remove_if(g_products.begin(), g_products.end(),
                        [&](const Product& q){ return q.id == pr->id; }), g_products.end());
                    setText(ID_STATUS, L"Demo: product deleted.");
                    applyTab();
#else
                    setBusy(true, L"Deleting product...");
                    Job* job = new Job(); job->kind = JOB_DELETE; job->productId = pr->id;
                    startJob(job);
#endif
                }
            }
            return 0;
        }
        case WM_GRID_OPEN_FOLDER: {
            int sel = (int)lp;
            if (sel >= 0 && sel < (int)g_categories.size()) {
                g_categoryFilter = g_categories[sel].name;
                g_stockFilter = 0;
                g_sectionFilter = g_categories[sel].section == L"decoration" ? 2 : 1;
                SendMessageW(ctl(ID_PROD_SECTION), CB_SETCURSEL, g_sectionFilter, 0);
                HWND combo = ctl(ID_PROD_CATEGORY);
                int idx = (int)SendMessageW(combo, CB_FINDSTRINGEXACT, -1,
                                            (LPARAM)g_categoryFilter.c_str());
                SendMessageW(combo, CB_SETCURSEL, idx >= 0 ? idx : 0, 0);
                g_tab = 1;
                applyTab();
            }
            return 0;
        }
        case WM_GRID_WHATSAPP: {
            int sel = (int)lp;
            if (sel >= 0 && sel < (int)g_customers.size()) {
                wstring digits;
                for (wchar_t c : g_customers[sel].mobile) if (iswdigit(c)) digits += c;
                if (digits.size() == 10) digits = L"91" + digits;
                if (!digits.empty()) {
                    wstring url = L"https://wa.me/" + digits;
                    ShellExecuteW(hwnd, L"open", url.c_str(), nullptr, nullptr, SW_SHOWNORMAL);
                }
            }
            return 0;
        }
        case WM_MOUSEWHEEL: {
            // forward wheel to the visible card grid under the cursor
            POINT pt{ GET_X_LPARAM(lp), GET_Y_LPARAM(lp) };
            HWND under = WindowFromPoint(pt);
            if (under && under != hwnd) {
                wchar_t cls[64] = L"";
                GetClassNameW(under, cls, 64);
                if (wcscmp(cls, L"A1Grid") == 0)
                    SendMessageW(under, WM_MOUSEWHEEL, wp, lp);
            }
            return 0;
        }
        case WM_JOB_DONE:
            handleJobDone((Job*)lp);
            return 0;
        case WM_EDITOR_DONE:
            handleEditorDone((EditorState*)lp);
            return 0;
        case WM_COMMAND: {
            int id = LOWORD(wp), code = HIWORD(wp);
            if (id == IDOK && !g_loggedIn) doLogin();
            else if (id == ID_LOGIN_BTN) doLogin();
            else if (id == ID_LOGIN_SHOW) {
                g_showLoginPass = !g_showLoginPass;
                DWORD selStart = 0, selEnd = 0;
                SendMessageW(ctl(ID_LOGIN_PASS), EM_GETSEL, (WPARAM)&selStart, (LPARAM)&selEnd);
                SendMessageW(ctl(ID_LOGIN_PASS), EM_SETPASSWORDCHAR,
                             g_showLoginPass ? 0 : L'\u25CF', 0);
                InvalidateRect(ctl(ID_LOGIN_PASS), nullptr, FALSE);
                InvalidateRect(ctl(ID_LOGIN_SHOW), nullptr, FALSE);
                SetFocus(ctl(ID_LOGIN_PASS));
                SendMessageW(ctl(ID_LOGIN_PASS), EM_SETSEL, selStart, selEnd);
            } else if (id == ID_SET_PASS_EYE) {
                g_showSetPass = !g_showSetPass;
                int passIds[] = { ID_SET_PASS_CUR, ID_SET_PASS_NEW, ID_SET_PASS_CONFIRM };
                for (int pid : passIds) {
                    SendMessageW(ctl(pid), EM_SETPASSWORDCHAR, g_showSetPass ? 0 : L'\u25CF', 0);
                    InvalidateRect(ctl(pid), nullptr, FALSE);
                }
                InvalidateRect(ctl(ID_SET_PASS_EYE), nullptr, FALSE);
            } else if (id == ID_DASH_SECTION_PRODUCTS || id == ID_DASH_SECTION_DECORATION) {
                g_sectionFilter = id == ID_DASH_SECTION_DECORATION ? 2 : 1;
                g_stockFilter = 0; g_categoryFilter.clear();
                SendMessageW(ctl(ID_PROD_SECTION), CB_SETCURSEL, g_sectionFilter, 0);
                SendMessageW(ctl(ID_PROD_CATEGORY), CB_SETCURSEL, 0, 0);
                g_tab = 1;
                applyTab();
            } else if (isNavId(id)) {
                g_tab = navTabForId(id);
                if (id == ID_NAV_PRODUCTS) { /* keep filters */ }
                applyTab();
                refreshAll(L"Refreshing...");
            } else if (id == ID_SIGNOUT || id == ID_SET_SIGNOUT) doSignOut();
            else if (id == ID_REFRESH || id == ID_SET_REFRESH) refreshAll();
            else if (id == ID_DASH_LOW || id == ID_DASH_OUT) {
                g_stockFilter = id == ID_DASH_LOW ? 1 : 2;
                g_categoryFilter.clear(); g_sectionFilter = 0;
                SendMessageW(ctl(ID_PROD_SECTION), CB_SETCURSEL, 0, 0);
                SendMessageW(ctl(ID_PROD_CATEGORY), CB_SETCURSEL, 0, 0);
                g_tab = 1;
                applyTab();
            } else if (id == ID_PROD_STOCK_CLEAR) {
                g_stockFilter = 0;
                applyTab();
            } else if (id == ID_CUST_MONTH_THIS || id == ID_CUST_MONTH_PREV) {
                g_monthlyPeriod = id == ID_CUST_MONTH_THIS ? 0 : 1;
                fillMonthlyLogins();
                InvalidateRect(ctl(ID_CUST_MONTH_THIS), nullptr, TRUE);
                InvalidateRect(ctl(ID_CUST_MONTH_PREV), nullptr, TRUE);
            } else if (id == ID_SET_PASS_BTN) {
                if (g_isDeveloper) {
                    g_passMsgOk = false;
                    setText(ID_SET_PASS_MSG, L"The developer password cannot be changed here.");
                } else {
                    wstring cur = getText(ctl(ID_SET_PASS_CUR));
                    wstring next = getText(ctl(ID_SET_PASS_NEW));
                    wstring confirm = getText(ctl(ID_SET_PASS_CONFIRM));
                    g_passMsgOk = false;
                    if (cur.empty() || next.empty() || confirm.empty())
                        setText(ID_SET_PASS_MSG, L"Fill all password fields.");
                    else if (next.size() < 6)
                        setText(ID_SET_PASS_MSG, L"New password must be at least 6 characters.");
                    else if (next != confirm)
                        setText(ID_SET_PASS_MSG, L"New passwords do not match.");
                    else {
#ifdef A1_DEMO_MODE
                        g_passMsgOk = true;
                        setText(ID_SET_PASS_MSG, L"Demo: password changed successfully.");
                        SetWindowTextW(ctl(ID_SET_PASS_CUR), L"");
                        SetWindowTextW(ctl(ID_SET_PASS_NEW), L"");
                        SetWindowTextW(ctl(ID_SET_PASS_CONFIRM), L"");
#else
                        setText(ID_SET_PASS_MSG, L"");
                        setBusy(true, L"Changing password...");
                        Job* job = new Job(); job->kind = JOB_CHANGE_PASSWORD;
                        wstring body = L"{\"current_password\":\"" + jsonEscape(cur) +
                                       L"\",\"new_password\":\"" + jsonEscape(next) + L"\"}";
                        job->bodyUtf8 = wideToUtf8(body);
                        startJob(job);
#endif
                    }
                    InvalidateRect(ctl(ID_SET_PASS_MSG), nullptr, TRUE);
                }
            } else if (id == ID_DASH_ADD || id == ID_PROD_ADD) openEditor(nullptr);
            else if (id == ID_PROD_EDIT) {
                if (const Product* p = selectedProduct()) {
                    Product copy = *p; openEditor(&copy);
                } else setText(ID_STATUS, L"Select a product first, then tap Edit Product.");
            } else if (id == ID_PROD_DELETE) {
                if (const Product* p = selectedProduct()) {
                    wstring text = L"Are you sure you want to delete \"" + p->name + L"\"? This cannot be undone.";
                    if (MessageBoxW(hwnd, text.c_str(), L"Delete product?",
                                    MB_YESNO | MB_ICONWARNING | MB_DEFBUTTON2) == IDYES) {
                        setBusy(true, L"Deleting product...");
                        Job* job = new Job(); job->kind = JOB_DELETE; job->productId = p->id;
                        startJob(job);
                    }
                } else setText(ID_STATUS, L"Select a product first, then tap Delete.");
            } else if (id == ID_PROD_SEARCH && code == EN_CHANGE) {
                fillProducts();
            } else if (id == ID_PROD_SECTION && code == CBN_SELCHANGE) {
                g_sectionFilter = (int)SendMessageW(ctl(ID_PROD_SECTION), CB_GETCURSEL, 0, 0);
                fillProducts();
            } else if (id == ID_PROD_SORT && code == CBN_SELCHANGE) {
                g_sortMode = (int)SendMessageW(ctl(ID_PROD_SORT), CB_GETCURSEL, 0, 0);
                fillProducts();
            } else if (id == ID_PROD_CATEGORY && code == CBN_SELCHANGE) {
                int sel = (int)SendMessageW(ctl(ID_PROD_CATEGORY), CB_GETCURSEL, 0, 0);
                g_categoryFilter = (sel > 0 && sel - 1 < (int)g_categories.size())
                    ? g_categories[sel - 1].name : L"";
                fillProducts();
            } else if (id == ID_FOLDER_ADD) {
                openFolderDialog(hwnd, false, L"product");
            } else if (id == ID_FOLDER_DELETE) {
                int sel = gridSelectedIndex(ID_FOLDER_LIST);
                if (sel < 0 || sel >= (int)g_categories.size()) {
                    setText(ID_STATUS, L"Select a folder first, then tap Delete Folder.");
                } else {
                    Category cat = g_categories[sel];
                    if (cat.count > 0) {
                        wstring text = L"Folder \"" + cat.name + L"\" has " +
                            std::to_wstring(cat.count) +
                            L" product(s). Move or delete those products first, then delete the folder.";
                        MessageBoxW(hwnd, text.c_str(), L"Folder is not empty",
                                    MB_OK | MB_ICONWARNING);
                    } else if (cat.id <= 0) {
                        MessageBoxW(hwnd, L"Please tap Refresh first, then delete the folder.",
                                    kAppTitle, MB_OK | MB_ICONWARNING);
                    } else {
                        wstring text = L"Are you sure you want to delete the empty folder \"" +
                            cat.name + L"\"?";
                        if (MessageBoxW(hwnd, text.c_str(), L"Delete folder?",
                                        MB_YESNO | MB_ICONWARNING | MB_DEFBUTTON2) == IDYES) {
#ifdef A1_DEMO_MODE
                            g_categories.erase(g_categories.begin() + sel);
                            setText(ID_STATUS, L"Demo: folder deleted.");
                            applyTab();
#else
                            setBusy(true, L"Deleting folder...");
                            Job* job = new Job(); job->kind = JOB_FOLDER_DELETE;
                            job->folderId = cat.id; job->folderName = cat.name;
                            startJob(job);
#endif
                        }
                    }
                }
            } else if (id == ID_CUST_WHATSAPP) {
                int sel = gridSelectedIndex(ID_CUST_LIST);
                if (sel >= 0 && sel < (int)g_customers.size()) {
                    wstring digits;
                    for (wchar_t c : g_customers[sel].mobile) if (iswdigit(c)) digits += c;
                    if (digits.size() == 10) digits = L"91" + digits;
                    wstring url = L"https://wa.me/" + digits;
                    ShellExecuteW(hwnd, L"open", url.c_str(), nullptr, nullptr, SW_SHOWNORMAL);
                } else setText(ID_STATUS, L"Select a customer first.");
            } else if (id == ID_SET_STORE) {
                wstring url = wstring(kLiveSite) + L"/";
                ShellExecuteW(hwnd, L"open", url.c_str(), nullptr, nullptr, SW_SHOWNORMAL);
            } else if (id == ID_SET_DARK) {
                g_dark = !g_dark;
                regSetDword(L"Dark", g_dark ? 1 : 0);
                setText(ID_SET_DARK, g_dark ? L"On" : L"Off");
                applyThemeToControls();
                layout();
            }
            return 0;
        }
        case WM_KEYDOWN:
            if (wp == VK_RETURN && !g_loggedIn) { doLogin(); return 0; }
            if (wp == VK_F5 && g_loggedIn) { refreshAll(); return 0; }
            break;
        case WM_DESTROY:
            PostQuitMessage(0);
            return 0;
    }
    return DefWindowProcW(hwnd, msg, wp, lp);
}


// ------------------------------------------------------------------ demo mode (test builds only)
// Built only with -DA1_DEMO_MODE for Wine screenshots/input tests.
// The shipped EXE is built without it and always uses the live API.
#ifdef A1_DEMO_MODE
static const char* kDemoImg_pink = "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";
static const char* kDemoImg_purple = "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";
static const char* kDemoImg_orange = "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";

static void loadDemoData() {
    g_userName = L"Shop Admin"; g_username = L"owner"; g_accountType = L"Owner";
    g_isDeveloper = false; g_hasStats = true;
    g_categories = {
        {1, L"School Bags", L"product", 42}, {2, L"Stationery", L"product", 38},
        {3, L"Toys & Games", L"product", 27}, {4, L"Birthday Decor", L"decoration", 18},
        {5, L"Balloon Decor", L"decoration", 12}, {6, L"Gift Hampers", L"product", 16},
    };
    auto img = [](const char* b64) {
        return wstring(L"data:image/jpeg;base64,") + utf8ToWide(b64);
    };
    g_products = {
        {101, 499, 799, 24, L"Premium School Backpack - Pink Panda Edition", L"School Bags",
         L"A1-1001", L"product", L"active", L"", img(kDemoImg_pink)},
        {102, 299, 499, 3, L"Geometry Box Set with Compass and Scale", L"Stationery",
         L"A1-1002", L"product", L"active", L"", img(kDemoImg_purple)},
        {103, 899, 1299, 0, L"Remote Control Racing Car", L"Toys & Games",
         L"A1-1003", L"product", L"active", L"", img(kDemoImg_orange)},
        {104, 1499, 2199, 8, L"Birthday Balloon Arch Decoration Kit", L"Birthday Decor",
         L"DEC-201", L"decoration", L"active", L"", img(kDemoImg_pink)},
        {105, 199, 299, 56, L"Gel Pen Pack of 10 - Smooth Writing", L"Stationery",
         L"A1-1005", L"product", L"active", L"", L""},
        {106, 649, 999, 2, L"Luxury Gift Hamper with Chocolates", L"Gift Hampers",
         L"A1-1006", L"product", L"active", L"", img(kDemoImg_purple)},
        {107, 349, 549, 18, L"LED Fairy Lights - Warm White 10m", L"Balloon Decor",
         L"DEC-207", L"decoration", L"active", L"", L""},
        {108, 799, 1199, 12, L"Water Bottle Steel 1 Litre - Leak Proof", L"School Bags",
         L"A1-1008", L"product", L"active", L"", img(kDemoImg_orange)},
        {109, 249, 399, 0, L"Drawing Colour Set 48 Shades", L"Stationery",
         L"A1-1009", L"product", L"inactive", L"", L""},
        {110, 1199, 1799, 5, L"Princess Theme Birthday Decoration Set", L"Birthday Decor",
         L"DEC-210", L"decoration", L"active", L"", img(kDemoImg_pink)},
        {111, 549, 849, 31, L"Soft Toy Teddy Bear - Big Size", L"Toys & Games",
         L"A1-1011", L"product", L"active", L"", img(kDemoImg_purple)},
        {112, 179, 279, 44, L"Notebook Pack of 6 - A4 Size", L"Stationery",
         L"A1-1012", L"product", L"active", L"", L""},
    };
    g_customers = {
        {L"Neeraj Saxena", L"9876543210", L"2026-12-10"},
        {L"Priya Sharma", L"9812345678", L"2026-12-12"},
        {L"Rahul Verma", L"9900112233", L"2026-12-14"},
        {L"Ananya Gupta", L"9765432109", L"2026-12-15"},
        {L"Vikash Yadav", L"9654321098", L"2026-12-17"},
        {L"Sneha Singh", L"9543210987", L"2026-12-18"},
    };
    SYSTEMTIME now; GetLocalTime(&now);
    wchar_t mk[16]; swprintf(mk, 16, L"%04d-%02d", now.wYear, now.wMonth);
    int pm = now.wMonth - 1, py = now.wYear; if (pm < 1) { pm = 12; py--; }
    wchar_t pk[16]; swprintf(pk, 16, L"%04d-%02d", py, pm);
    g_monthlyLogins = {
        {mk, 9, {{L"owner", L"Owner", 6}, {L"thedevofweb", L"Developer", 3}}},
        {pk, 5, {{L"owner", L"Owner", 4}, {L"thedevofweb", L"Developer", 1}}},
    };
    stTotal = 153; stActive = 148; stOut = 5; stDecoration = 30;
    stProductItems = 123; stCustomers = 86;
    HWND combo = ctl(ID_PROD_CATEGORY);
    SendMessageW(combo, CB_RESETCONTENT, 0, 0);
    SendMessageW(combo, CB_ADDSTRING, 0, (LPARAM)L"All Categories");
    for (auto& c : g_categories) SendMessageW(combo, CB_ADDSTRING, 0, (LPARAM)c.name.c_str());
    SendMessageW(combo, CB_SETCURSEL, 0, 0);
}
#endif

// ------------------------------------------------------------------ entry
static Gdiplus::Bitmap* loadLogoFromResource() {
    HRSRC res = FindResourceW(nullptr, MAKEINTRESOURCEW(2), RT_RCDATA);
    if (!res) return nullptr;
    HGLOBAL mem = LoadResource(nullptr, res);
    DWORD size = SizeofResource(nullptr, res);
    void* data = LockResource(mem);
    return bitmapFromBytes((BYTE*)data, size);
}
int WINAPI wWinMain(HINSTANCE inst, HINSTANCE, LPWSTR, int showCmd) {
    // Per-monitor DPI awareness (manifest also declares it)
    using SetCtxFn = BOOL(WINAPI*)(DPI_AWARENESS_CONTEXT);
    if (HMODULE u32 = GetModuleHandleW(L"user32.dll"))
        if (auto fn = (SetCtxFn)GetProcAddress(u32, "SetProcessDpiAwarenessContext"))
            fn(DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2);
    INITCOMMONCONTROLSEX icc{ sizeof(icc), ICC_STANDARD_CLASSES };
    InitCommonControlsEx(&icc);
    Gdiplus::GdiplusStartupInput gdiInput;
    Gdiplus::GdiplusStartup(&g_gdiplus, &gdiInput, nullptr);
    g_dark = regGetDword(L"Dark", 0) != 0;
    rebuildBrushes();
    // initial scale from primary monitor DPI
    HDC screen = GetDC(nullptr);
    g_scale = GetDeviceCaps(screen, LOGPIXELSX) / 96.0;
    ReleaseDC(nullptr, screen);
    rebuildFonts();
    g_logoBmp = loadLogoFromResource();

    WNDCLASSW wc{};
    wc.style = CS_HREDRAW | CS_VREDRAW | CS_DBLCLKS;
    wc.lpfnWndProc = mainProc;
    wc.hInstance = inst;
    wc.hCursor = LoadCursorW(nullptr, IDC_ARROW);
    wc.hIcon = LoadIconW(inst, MAKEINTRESOURCEW(1));
    wc.hbrBackground = (HBRUSH)(COLOR_WINDOW + 1);
    wc.lpszClassName = L"A1Main";
    RegisterClassW(&wc);
    WNDCLASSW grid{}; grid.style = CS_HREDRAW | CS_VREDRAW | CS_DBLCLKS;
    grid.lpfnWndProc = gridProc; grid.hInstance = inst;
    grid.hCursor = LoadCursorW(nullptr, IDC_ARROW); grid.lpszClassName = L"A1Grid";
    RegisterClassW(&grid);
    WNDCLASSW panel{}; panel.style = CS_HREDRAW | CS_VREDRAW;
    panel.lpfnWndProc = panelProc; panel.hInstance = inst;
    panel.hCursor = LoadCursorW(nullptr, IDC_ARROW); panel.lpszClassName = L"A1Panel";
    RegisterClassW(&panel);
    WNDCLASSW photo{}; photo.lpfnWndProc = photoProc; photo.hInstance = inst;
    photo.hCursor = LoadCursorW(nullptr, IDC_ARROW); photo.lpszClassName = L"A1Photo";
    RegisterClassW(&photo);
    WNDCLASSW editor{}; editor.lpfnWndProc = editorProc; editor.hInstance = inst;
    editor.hbrBackground = (HBRUSH)(COLOR_WINDOW + 1);
    editor.hbrBackground = (HBRUSH)(COLOR_WINDOW + 1);
    editor.hCursor = LoadCursorW(nullptr, IDC_ARROW);
    editor.hIcon = LoadIconW(inst, MAKEINTRESOURCEW(1));
    editor.lpszClassName = L"A1Editor";
    RegisterClassW(&editor);
    WNDCLASSW folderDlg{}; folderDlg.lpfnWndProc = folderDlgProc; folderDlg.hInstance = inst;
    folderDlg.hbrBackground = (HBRUSH)(COLOR_WINDOW + 1);
    folderDlg.hCursor = LoadCursorW(nullptr, IDC_ARROW);
    folderDlg.hIcon = LoadIconW(inst, MAKEINTRESOURCEW(1));
    folderDlg.lpszClassName = L"A1FolderDlg";
    RegisterClassW(&folderDlg);

    int w = S(1180), h = S(760);
    int x = (GetSystemMetrics(SM_CXSCREEN) - w) / 2;
    int y = (GetSystemMetrics(SM_CYSCREEN) - h) / 2;
    HWND hwnd = CreateWindowExW(0, L"A1Main", kAppTitle,
        WS_OVERLAPPEDWINDOW | WS_CLIPCHILDREN, x, y, w, h, nullptr, nullptr, inst, nullptr);
    if (!hwnd) return 1;
    ShowWindow(hwnd, showCmd);
    UpdateWindow(hwnd);

#ifdef A1_DEMO_MODE
    showLogin();
#else
    wstring savedToken, savedUser;
    if (loadRemembered(savedToken, savedUser)) {
        g_token = savedToken;
        SetWindowTextW(ctl(ID_LOGIN_USER), savedUser.c_str());
        SendMessageW(ctl(ID_LOGIN_REMEMBER), BM_SETCHECK, BST_CHECKED, 0);
        showMain();
        refreshAll();
    } else {
        if (!savedUser.empty()) SetWindowTextW(ctl(ID_LOGIN_USER), savedUser.c_str());
        showLogin();
    }

#endif
    MSG msg;
    while (GetMessageW(&msg, nullptr, 0, 0) > 0) {
        // Dialog keyboard handling (Tab/Enter/Esc) for whichever window is
        // active: editor and folder dialogs included, not only the main window.
        HWND dlg = g_main;
        if (g_folderDlg && g_folderDlg->hwnd) dlg = g_folderDlg->hwnd;
        else if (g_editor && g_editor->hwnd) dlg = g_editor->hwnd;
        if (!IsDialogMessageW(dlg, &msg)) {
            TranslateMessage(&msg);
            DispatchMessageW(&msg);
        }
    }
    for (auto& kv : g_thumbs) delete kv.second.bmp;
    delete g_logoBmp;
    Gdiplus::GdiplusShutdown(g_gdiplus);
    return (int)msg.wParam;
}
