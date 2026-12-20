// A1 Decoration Admin - native Windows app (Win32 + WinHTTP).
// No Electron, no WebView, no embedded browser. Talks directly to the
// A1 Decoration store API over HTTPS, same as the native Android admin app.
#define WIN32_LEAN_AND_MEAN
#define _WIN32_WINNT 0x0A00
#define NOMINMAX
#include <windows.h>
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
static const wchar_t* kVersionText = L"A1 Decoration Admin v1.2 (Native Windows)";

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
    HINTERNET session = WinHttpOpen(L"A1DecorationAdmin/1.2 (Native Windows)",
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
struct MonthUser { wstring name, mobileMasked; long long logins = 0, registrations = 0, total = 0; };
struct MonthLogins { wstring month; long long total = 0, logins = 0, registrations = 0, uniqueCustomers = 0; vector<MonthUser> customers; };

static HWND g_main = nullptr;
static wstring g_token, g_userName, g_username, g_accountType;
static bool g_isDeveloper = false;
static vector<Product> g_products;
static vector<Category> g_categories;
static vector<Customer> g_customers;
static vector<MonthLogins> g_monthlyLogins;
static int g_monthlyPeriod = 0;
static int g_stockFilter = 0;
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
             fSmall = nullptr, fStatNum = nullptr, fNav = nullptr;
static HFONT makeFont(int pt, bool bold) {
    int h = -MulDiv(pt, (int)lround(96 * g_scale), 72);
    return CreateFontW(h, 0, 0, 0, bold ? FW_BOLD : FW_NORMAL, FALSE, FALSE, FALSE,
        DEFAULT_CHARSET, OUT_DEFAULT_PRECIS, CLIP_DEFAULT_PRECIS, CLEARTYPE_QUALITY,
        DEFAULT_PITCH | FF_DONTCARE, L"Segoe UI");
}
static void rebuildFonts() {
    HFONT* all[] = { &fTitle, &fHeading, &fBody, &fBodyBold, &fSmall, &fStatNum, &fNav };
    for (auto f : all) if (*f) { DeleteObject(*f); *f = nullptr; }
    fTitle = makeFont(22, true);
    fHeading = makeFont(19, true);
    fBody = makeFont(11, false);
    fBodyBold = makeFont(11, true);
    fSmall = makeFont(9, false);
    fStatNum = makeFont(24, true);
    fNav = makeFont(11, true);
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
    ID_SET_PASS_LBL_CONFIRM, ID_SET_PASS_CONFIRM, ID_SET_PASS_MSG, ID_SET_PASS_BTN
};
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
    HWND h = CreateWindowExW(0, cls, text, WS_CHILD | style, 0, 0, 10, 10,
        parent, (HMENU)(INT_PTR)id, GetModuleHandleW(nullptr), nullptr);
    if (font) SendMessageW(h, WM_SETFONT, (WPARAM)font, TRUE);
    return h;
}
static HWND mkButton(HWND parent, const wchar_t* text, int id) {
    return mk(parent, L"BUTTON", text, BS_OWNERDRAW | WS_TABSTOP, id, fBodyBold);
}
static HWND mkStatic(HWND parent, const wchar_t* text, int id, HFONT font, DWORD extra = 0) {
    return mk(parent, L"STATIC", text, SS_LEFT | extra, id, font);
}
static HWND mkEdit(HWND parent, int id, DWORD extra = 0) {
    HWND h = CreateWindowExW(WS_EX_CLIENTEDGE, L"EDIT", L"",
        WS_CHILD | WS_TABSTOP | ES_AUTOHSCROLL | extra, 0, 0, 10, 10,
        parent, (HMENU)(INT_PTR)id, GetModuleHandleW(nullptr), nullptr);
    SendMessageW(h, WM_SETFONT, (WPARAM)fBody, TRUE);
    return h;
}
static void place(int id, int x, int y, int w, int h, bool show = true) {
    HWND c = ctl(id);
    if (!c) return;
    MoveWindow(c, S(x), S(y), S(w), S(h), TRUE);
    ShowWindow(c, show ? SW_SHOW : SW_HIDE);
}
static void showCtl(int id, bool show) { if (HWND c = ctl(id)) ShowWindow(c, show ? SW_SHOW : SW_HIDE); }

// ------------------------------------------------------------------ panel (rounded card / stat card)
struct PanelData { wstring value, label; bool stat = false; bool logo = false; };
static LRESULT CALLBACK panelProc(HWND hwnd, UINT msg, WPARAM wp, LPARAM lp) {
    PanelData* d = (PanelData*)GetWindowLongPtrW(hwnd, GWLP_USERDATA);
    if (msg == WM_NCCREATE) {
        d = new PanelData();
        SetWindowLongPtrW(hwnd, GWLP_USERDATA, (LONG_PTR)d);
        return DefWindowProcW(hwnd, msg, wp, lp);
    }
    if (msg == WM_DESTROY) { delete d; return 0; }
    if (msg == WM_PAINT) {
        PAINTSTRUCT ps; HDC dc = BeginPaint(hwnd, &ps);
        RECT rc; GetClientRect(hwnd, &rc);
        FillRect(dc, &rc, g_brBg);
        HBRUSH cardBrush = CreateSolidBrush(P().card);
        HPEN pen = CreatePen(PS_SOLID, std::max(1, S(1)), P().border);
        HGDIOBJ oldB = SelectObject(dc, cardBrush), oldP = SelectObject(dc, pen);
        int r = S(18);
        RoundRect(dc, rc.left, rc.top, rc.right - 1, rc.bottom - 1, r, r);
        SelectObject(dc, oldB); SelectObject(dc, oldP);
        DeleteObject(cardBrush); DeleteObject(pen);
        if (d && d->logo && g_logoBmp) {
            Gdiplus::Graphics g(dc);
            g.SetInterpolationMode(Gdiplus::InterpolationModeHighQualityBicubic);
            int size = S(168);
            int lx = rc.left + (rc.right - rc.left - size) / 2;
            g.DrawImage(g_logoBmp, lx, rc.top + S(18), size, size);
        }
        if (d && d->stat) {
            SetBkMode(dc, TRANSPARENT);
            RECT vr = { rc.left + S(16), rc.top + S(10), rc.right - S(10), rc.top + S(52) };
            SelectObject(dc, fStatNum);
            SetTextColor(dc, g_dark ? RGB(255,156,203) : P().primaryDark);
            DrawTextW(dc, d->value.c_str(), -1, &vr, DT_LEFT | DT_SINGLELINE | DT_VCENTER);
            RECT lr = { rc.left + S(16), rc.top + S(52), rc.right - S(10), rc.bottom - S(6) };
            SelectObject(dc, fBodyBold);
            SetTextColor(dc, P().muted);
            DrawTextW(dc, d->label.c_str(), -1, &lr, DT_LEFT | DT_SINGLELINE | DT_VCENTER);
        }
        EndPaint(hwnd, &ps);
        return 0;
    }
    return DefWindowProcW(hwnd, msg, wp, lp);
}
static void setStat(int id, const wstring& label, long long value) {
    HWND h = ctl(id); if (!h) return;
    PanelData* d = (PanelData*)GetWindowLongPtrW(h, GWLP_USERDATA);
    if (d) { d->stat = true; d->label = label; d->value = std::to_wstring(value); }
    InvalidateRect(h, nullptr, TRUE);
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
    int ids[] = { ID_LOGIN_BTN, ID_REFRESH, ID_PROD_ADD, ID_PROD_EDIT, ID_PROD_DELETE,
                  ID_DASH_ADD, ID_SET_REFRESH, ID_FOLDER_ADD, ID_FOLDER_DELETE, ID_SET_PASS_BTN };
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
static void refreshAll(const wchar_t* status = L"Loading store data...") {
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
static void openEditor(const Product* existing);
static void sessionExpired();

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
                    m.logins = item.i(L"logins");
                    m.registrations = item.i(L"registrations");
                    m.uniqueCustomers = item.i(L"unique_customers");
                    // Monthly Logins = website customers only. The legacy
                    // "users" array is intentionally not read here.
                    if (const Json* custs = item.get(L"customers"); custs && custs->type == Json::Arr)
                        for (auto& u : custs->arr)
                            m.customers.push_back({ u.s(L"name"), u.s(L"mobile_masked"),
                                u.i(L"logins"), u.i(L"registrations"), u.i(L"total") });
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

// ------------------------------------------------------------------ list helpers
static void listClear(HWND lv) { ListView_DeleteAllItems(lv); }
static void listAddRow(HWND lv, const vector<wstring>& cols, LPARAM data = 0) {
    LVITEMW item{};
    item.mask = LVIF_TEXT | LVIF_PARAM;
    item.iItem = ListView_GetItemCount(lv);
    item.pszText = (LPWSTR)cols[0].c_str();
    item.lParam = data;
    int idx = ListView_InsertItem(lv, &item);
    for (size_t c = 1; c < cols.size(); c++)
        ListView_SetItemText(lv, idx, (int)c, (LPWSTR)cols[c].c_str());
}
static void styleList(HWND lv) {
    ListView_SetExtendedListViewStyle(lv, LVS_EX_FULLROWSELECT | LVS_EX_DOUBLEBUFFER);
    ListView_SetBkColor(lv, P().card);
    ListView_SetTextBkColor(lv, P().card);
    ListView_SetTextColor(lv, P().text);
}
static void fitColumns(int listId, const vector<int>& base, int totalUnscaled) {
    HWND lv = ctl(listId); if (!lv) return;
    int sum = 0; for (int b : base) sum += b;
    if (sum <= 0) return;
    for (size_t i = 0; i < base.size(); i++) {
        int w = (int)lround((double)base[i] / sum * totalUnscaled);
        ListView_SetColumnWidth(lv, (int)i, S(w));
    }
}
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
    return out;
}
static vector<wstring> productCols(const Product& p) {
    return { p.name, p.category, p.sku,
             p.section == L"decoration" ? L"Decoration" : L"Product",
             money(p.price), p.mrp > p.price ? money(p.mrp) : L"-",
             std::to_wstring(p.stock),
             p.status == L"active" ? L"Active" : L"Inactive" };
}
static void fillProducts() {
    HWND lv = ctl(ID_PROD_LIST);
    listClear(lv);
    auto vis = visibleProducts();
    g_visibleProductIds.clear();
    for (auto* p : vis) {
        listAddRow(lv, productCols(*p), (LPARAM)p->id);
        g_visibleProductIds.push_back(p->id);
    }
    setText(ID_PROD_COUNT, std::to_wstring(vis.size()) + L" of " +
            std::to_wstring(g_products.size()) + L" products");
    if (g_stockFilter == 1) setText(ID_PROD_HEADING, L"Low Stock");
    else if (g_stockFilter == 2) setText(ID_PROD_HEADING, L"Out of Stock");
    else setText(ID_PROD_HEADING, g_categoryFilter.empty() ? L"Products" : g_categoryFilter);
}
static void fillDashboard() {
    setText(ID_DASH_SUB, L"Welcome back, " + displayName() + L". Here is your store at a glance.");
    long long total = g_hasStats ? stTotal : (long long)g_products.size();
    setStat(ID_STAT_0, L"Total Products", total);
    setStat(ID_STAT_1, L"Live Products", stActive);
    setStat(ID_STAT_2, L"Categories", (long long)g_categories.size());
    setStat(ID_STAT_3, L"Customers", g_hasStats ? stCustomers : (long long)g_customers.size());
    setStat(ID_STAT_4, L"Products Section", g_hasStats ? stProductItems : total - stDecoration);
    setStat(ID_STAT_5, L"Decoration Items", stDecoration);
    long long lowCount = 0, outCount = 0;
    for (auto& p : g_products) {
        if (p.status != L"active") continue;
        if (p.stock == 0) outCount++;
        else if (p.stock <= 5) lowCount++;
    }
    setText(ID_DASH_LOW, L"Low Stock:  " + std::to_wstring(lowCount) +
            L" product(s)  (1-5 pieces left)  -  tap to view");
    setText(ID_DASH_OUT, L"Out of Stock:  " + std::to_wstring(outCount) +
            L" product(s)  (needs restocking)  -  tap to view");
    setText(ID_DASH_WARN, outCount > 0
        ? std::to_wstring(outCount) + L" product(s) are out of stock."
        : (lowCount > 0 ? std::to_wstring(lowCount) + L" product(s) are low on stock." : L""));
    HWND lv = ctl(ID_DASH_LIST);
    listClear(lv);
    int shown = 0;
    for (auto& p : g_products) {
        if (shown++ >= 8) break;
        listAddRow(lv, productCols(p), (LPARAM)p.id);
    }
}
static void fillFolders() {
    HWND lv = ctl(ID_FOLDER_LIST);
    listClear(lv);
    for (auto& c : g_categories)
        listAddRow(lv, { c.name,
                         c.section == L"decoration" ? L"Decoration" : L"Products",
                         std::to_wstring(c.count) + L" items" }, (LPARAM)c.id);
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
    if (!found || found->customers.empty()) {
        setText(ID_CUST_MONTH_DETAILS,
            L"No customer logins in " + monthLabel(key) +
            L".\r\nWebsite customer sign-ins and new registrations will appear here." +
            L"\r\nCounting starts from the day this update is published.");
        return;
    }
    wstring details = std::to_wstring(found->total) + L" total \u00b7 " +
        std::to_wstring(found->logins) + L" sign-ins \u00b7 " +
        std::to_wstring(found->registrations) + L" new registrations \u00b7 " +
        std::to_wstring(found->uniqueCustomers) + L" customers";
    for (auto& u : found->customers) {
        details += L"\r\n" + (u.name.empty() ? wstring(L"Customer") : u.name) +
                   (u.mobileMasked.empty() ? wstring() : L" " + u.mobileMasked) +
                   L" \u2014 " + std::to_wstring(u.logins) +
                   (u.logins == 1 ? L" sign-in" : L" sign-ins") +
                   (u.registrations > 0 ? L" \u00b7 " + std::to_wstring(u.registrations) +
                       L" new registration" : wstring()) +
                   L" \u00b7 " + std::to_wstring(u.total) + L" total";
    }
    setText(ID_CUST_MONTH_DETAILS, details);
}
static void fillCustomers() {
    setText(ID_CUST_SUB, std::to_wstring(g_customers.size()) + L" registered customers.");
    fillMonthlyLogins();
    HWND lv = ctl(ID_CUST_LIST);
    listClear(lv);
    for (auto& c : g_customers) {
        wstring joined = c.created.size() >= 10 ? c.created.substr(0, 10) : c.created;
        listAddRow(lv, { c.name, c.mobile, joined });
    }
}
static void fillSettings() {
    setText(ID_SET_NAME, displayName());
    setText(ID_SET_TYPE, accountTypeText() + L" Account");
    setText(ID_SET_DETAILS,
        L"Account Type:  " + accountTypeText() + L"\r\n"
        L"Store:  A1 Decoration\r\n"
        L"Live Website:  a1decor.pages.dev\r\n"
        L"Access:  " + accessText());
    SendMessageW(ctl(ID_SET_DARK), BM_SETCHECK, g_dark ? BST_CHECKED : BST_UNCHECKED, 0);
}

// ------------------------------------------------------------------ layout
enum {
    ID_LOGIN_TITLE = 200, ID_LOGIN_SUB, ID_LOGIN_LBL_USER, ID_LOGIN_LBL_PASS, ID_LOGIN_FOOTER,
    ID_SET_LBL_DARK, ID_PROD_LBL_SEARCH
};
static const int kSidebarW = 216;
static void hideAllContent() {
    int ids[] = { ID_LOGIN_CARD, ID_LOGIN_TITLE, ID_LOGIN_SUB, ID_LOGIN_LBL_USER, ID_LOGIN_LBL_PASS,
        ID_LOGIN_USER, ID_LOGIN_PASS, ID_LOGIN_SHOW, ID_LOGIN_REMEMBER, ID_LOGIN_BTN, ID_LOGIN_ERROR,
        ID_LOGIN_FOOTER,
        ID_NAV_DASH, ID_NAV_PRODUCTS, ID_NAV_FOLDERS, ID_NAV_CUSTOMERS, ID_NAV_SETTINGS,
        ID_SIGNOUT, ID_REFRESH, ID_STATUS,
        ID_DASH_HEADING, ID_DASH_SUB, ID_DASH_WARN, ID_DASH_ADD, ID_DASH_RECENT_LABEL, ID_DASH_LIST,
    ID_DASH_LOW, ID_DASH_OUT,
        ID_STAT_0, ID_STAT_1, ID_STAT_2, ID_STAT_3, ID_STAT_4, ID_STAT_5,
        ID_PROD_HEADING, ID_PROD_SEARCH, ID_PROD_SECTION, ID_PROD_CATEGORY, ID_PROD_ADD,
        ID_PROD_EDIT, ID_PROD_DELETE, ID_PROD_LIST, ID_PROD_COUNT, ID_PROD_STOCK_CLEAR,
        ID_FOLDER_LIST, ID_FOLDER_HEADING, ID_FOLDER_SUB, ID_FOLDER_ADD, ID_FOLDER_DELETE,
        ID_CUST_LIST, ID_CUST_HEADING, ID_CUST_SUB, ID_CUST_WHATSAPP,
    ID_CUST_MONTH_CARD, ID_CUST_MONTH_TITLE, ID_CUST_MONTH_SUB,
    ID_CUST_MONTH_THIS, ID_CUST_MONTH_PREV, ID_CUST_MONTH_HEADING, ID_CUST_MONTH_DETAILS,
        ID_SET_HEADING, ID_SET_CARD, ID_SET_NAME, ID_SET_TYPE, ID_SET_DETAILS, ID_SET_LBL_DARK,
        ID_SET_DARK, ID_SET_STORE, ID_SET_REFRESH, ID_SET_SIGNOUT, ID_SET_VERSION,
    ID_SET_PASS_CARD, ID_SET_PASS_TITLE, ID_SET_PASS_SUB,
    ID_SET_PASS_LBL_CUR, ID_SET_PASS_CUR, ID_SET_PASS_LBL_NEW, ID_SET_PASS_NEW,
    ID_SET_PASS_LBL_CONFIRM, ID_SET_PASS_CONFIRM, ID_SET_PASS_MSG, ID_SET_PASS_BTN };
    for (int id : ids) showCtl(id, false);
}
static void layout() {
    RECT rc; GetClientRect(g_main, &rc);
    int W = (int)(rc.right / g_scale), H = (int)(rc.bottom / g_scale);
    hideAllContent();
    if (!g_loggedIn) {
        int cardW = 430, cardH = 600;
        int cx = std::max(16, (W - cardW) / 2), cy = std::max(16, (H - cardH) / 2);
        place(ID_LOGIN_CARD, cx, cy, cardW, cardH);
        place(ID_LOGIN_TITLE, cx + 40, cy + 196, cardW - 80, 36);
        place(ID_LOGIN_SUB, cx + 40, cy + 234, cardW - 80, 24);
        place(ID_LOGIN_LBL_USER, cx + 40, cy + 272, cardW - 80, 20);
        place(ID_LOGIN_USER, cx + 40, cy + 294, cardW - 80, 34);
        place(ID_LOGIN_LBL_PASS, cx + 40, cy + 338, cardW - 80, 20);
        place(ID_LOGIN_PASS, cx + 40, cy + 360, cardW - 80, 34);
        place(ID_LOGIN_SHOW, cx + 40, cy + 402, 170, 24);
        place(ID_LOGIN_REMEMBER, cx + cardW - 190, cy + 402, 150, 24);
        place(ID_LOGIN_ERROR, cx + 40, cy + 430, cardW - 80, 40);
        place(ID_LOGIN_BTN, cx + 40, cy + 476, cardW - 80, 48);
        place(ID_LOGIN_FOOTER, cx + 40, cy + 536, cardW - 80, 22);
        InvalidateRect(g_main, nullptr, TRUE);
        return;
    }
    // sidebar
    int navIds[] = { ID_NAV_DASH, ID_NAV_PRODUCTS, ID_NAV_FOLDERS, ID_NAV_CUSTOMERS, ID_NAV_SETTINGS };
    for (int i = 0; i < 5; i++)
        place(navIds[i], 14, 150 + i * 56, kSidebarW - 28, 46);
    place(ID_SIGNOUT, 14, H - 70, kSidebarW - 28, 44);
    // content
    int x = kSidebarW + 28, cw = std::max(320, W - kSidebarW - 56);
    place(ID_REFRESH, W - 28 - 120, 24, 120, 40);
    place(ID_STATUS, x, H - 34, cw, 22);
    if (g_tab == 0) {
        place(ID_DASH_HEADING, x, 22, cw - 140, 38);
        place(ID_DASH_SUB, x, 62, cw, 24);
        int gap = 14, sw = (cw - gap * 2) / 3, sh = 84;
        int statIds[] = { ID_STAT_0, ID_STAT_1, ID_STAT_2, ID_STAT_3, ID_STAT_4, ID_STAT_5 };
        for (int i = 0; i < 6; i++)
            place(statIds[i], x + (i % 3) * (sw + gap), 100 + (i / 3) * (sh + gap), sw, sh);
        int y = 100 + 2 * (sh + gap) + 2;
        int stockW = (cw - gap) / 2;
        place(ID_DASH_LOW, x, y, stockW, 54);
        place(ID_DASH_OUT, x + stockW + gap, y, cw - stockW - gap, 54);
        place(ID_DASH_WARN, x, y + 62, cw, 24);
        place(ID_DASH_ADD, x, y + 90, 240, 44);
        place(ID_DASH_RECENT_LABEL, x, y + 148, cw, 28);
        place(ID_DASH_LIST, x, y + 180, cw, std::max(80, H - (y + 180) - 44));
        fitColumns(ID_DASH_LIST, {300,170,110,110,90,90,70,90}, cw - 4);
    } else if (g_tab == 1) {
        place(ID_PROD_HEADING, x, 22, cw - 140, 38);
        place(ID_PROD_SEARCH, x, 72, std::min(360, cw - 430), 34);
        place(ID_PROD_SECTION, x + std::min(360, cw - 430) + 12, 72, 170, 200);
        place(ID_PROD_CATEGORY, x + std::min(360, cw - 430) + 194, 72, 220, 200);
        place(ID_PROD_ADD, x, 120, 210, 44);
        place(ID_PROD_EDIT, x + 222, 120, 150, 44);
        place(ID_PROD_DELETE, x + 384, 120, 150, 44);
        place(ID_PROD_COUNT, x + 546, 132, 220, 24);
        place(ID_PROD_STOCK_CLEAR, x + cw - 210, 120, 210, 44, g_stockFilter != 0);
        place(ID_PROD_LIST, x, 178, cw, std::max(120, H - 178 - 44));
        fitColumns(ID_PROD_LIST, {300,170,110,110,90,90,70,90}, cw - 4);
    } else if (g_tab == 2) {
        place(ID_FOLDER_HEADING, x, 22, cw - 140, 38);
        place(ID_FOLDER_SUB, x, 62, cw, 24);
        place(ID_FOLDER_ADD, x, 96, 230, 46);
        place(ID_FOLDER_DELETE, x + 244, 96, 200, 46);
        place(ID_FOLDER_LIST, x, 158, cw, std::max(120, H - 158 - 44));
        fitColumns(ID_FOLDER_LIST, {420,160,140}, cw - 4);
    } else if (g_tab == 3) {
        place(ID_CUST_HEADING, x, 22, cw - 140, 38);
        place(ID_CUST_SUB, x, 62, cw, 24);
        int cardW = std::min(cw, 760);
        place(ID_CUST_MONTH_CARD, x, 92, cardW, 198);
        place(ID_CUST_MONTH_TITLE, x + 24, 104, cardW - 48, 28);
        place(ID_CUST_MONTH_SUB, x + 24, 132, cardW - 48, 22);
        place(ID_CUST_MONTH_THIS, x + 24, 158, 170, 38);
        place(ID_CUST_MONTH_PREV, x + 204, 158, 190, 38);
        place(ID_CUST_MONTH_HEADING, x + 24, 202, cardW - 48, 34);
        place(ID_CUST_MONTH_DETAILS, x + 24, 236, cardW - 48, 50);
        place(ID_CUST_WHATSAPP, x, 302, 220, 44);
        place(ID_CUST_LIST, x, 358, cw, std::max(100, H - 358 - 44));
        fitColumns(ID_CUST_LIST, {320,200,160}, cw - 4);
    } else {
        place(ID_SET_HEADING, x, 22, cw - 140, 38);
        bool showPass = !g_isDeveloper;
        int cardW = showPass ? std::min(520, (cw - 16) / 2) : std::min(560, cw);
        int cardH = 348;
        place(ID_SET_CARD, x, 78, cardW, cardH);
        place(ID_SET_NAME, x + 28, 100, cardW - 56, 34);
        place(ID_SET_TYPE, x + 28, 136, cardW - 56, 24);
        place(ID_SET_DETAILS, x + 28, 176, cardW - 56, 110);
        place(ID_SET_LBL_DARK, x + 28, 368, 220, 26);
        place(ID_SET_DARK, x + cardW - 120, 366, 92, 28);
        if (showPass) {
            int px = x + cardW + 16;
            place(ID_SET_PASS_CARD, px, 78, cardW, cardH);
            place(ID_SET_PASS_TITLE, px + 28, 100, cardW - 56, 30);
            place(ID_SET_PASS_SUB, px + 28, 132, cardW - 56, 22);
            place(ID_SET_PASS_LBL_CUR, px + 28, 162, cardW - 56, 20);
            place(ID_SET_PASS_CUR, px + 28, 184, cardW - 56, 34);
            place(ID_SET_PASS_LBL_NEW, px + 28, 226, cardW - 56, 20);
            place(ID_SET_PASS_NEW, px + 28, 248, cardW - 56, 34);
            place(ID_SET_PASS_LBL_CONFIRM, px + 28, 290, cardW - 56, 20);
            place(ID_SET_PASS_CONFIRM, px + 28, 312, cardW - 56, 34);
            place(ID_SET_PASS_MSG, px + 28, 352, cardW - 56, 24);
            place(ID_SET_PASS_BTN, px + 28, 380, cardW - 56, 38);
        }
        int by = 78 + cardH + 18;
        place(ID_SET_STORE, x, by, 240, 46);
        place(ID_SET_REFRESH, x + 254, by, 200, 46);
        place(ID_SET_SIGNOUT, x, by + 60, 240, 46);
        place(ID_SET_VERSION, x + 254, by + 72, 360, 22);
    }
    InvalidateRect(g_main, nullptr, TRUE);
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
                            const wstring& text, HFONT font, COLORREF cornerBg, bool border = false) {
    HBRUSH bg = CreateSolidBrush(cornerBg);
    FillRect(dc, &rc, bg); DeleteObject(bg);
    HBRUSH brush = CreateSolidBrush(fill);
    HPEN pen = CreatePen(PS_SOLID, std::max(1, S(1)), border ? P().border : fill);
    HGDIOBJ ob = SelectObject(dc, brush), op = SelectObject(dc, pen);
    int r = S(14);
    RoundRect(dc, rc.left, rc.top, rc.right - 1, rc.bottom - 1, r, r);
    SelectObject(dc, ob); SelectObject(dc, op);
    DeleteObject(brush); DeleteObject(pen);
    SetBkMode(dc, TRANSPARENT);
    SelectObject(dc, font);
    SetTextColor(dc, textColor);
    DrawTextW(dc, text.c_str(), -1, &rc, DT_CENTER | DT_SINGLELINE | DT_VCENTER);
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
static void paintMain(HWND hwnd, HDC dc) {
    RECT rc; GetClientRect(hwnd, &rc);
    FillRect(dc, &rc, g_brBg);
    if (!g_loggedIn) return;
    // sidebar gradient
    int sw = S(kSidebarW);
    for (int y = 0; y < rc.bottom; y += 4) {
        double t = rc.bottom ? (double)y / rc.bottom : 0;
        HBRUSH b = CreateSolidBrush(lerpColor(P().sidebarTop, P().sidebarBottom, t));
        RECT strip{ 0, y, sw, std::min((long)rc.bottom, (long)y + 4) };
        FillRect(dc, &strip, b);
        DeleteObject(b);
    }
    if (g_logoBmp) {
        Gdiplus::Graphics g(dc);
        g.SetInterpolationMode(Gdiplus::InterpolationModeHighQualityBicubic);
        int size = S(64);
        // white rounded backing so panda logo reads on pink
        HBRUSH wb = CreateSolidBrush(RGB(255,255,255));
        HPEN wp = CreatePen(PS_SOLID, 1, RGB(255,255,255));
        HGDIOBJ ob = SelectObject(dc, wb), op = SelectObject(dc, wp);
        RoundRect(dc, S(16), S(16), S(16) + size, S(16) + size, S(16), S(16));
        SelectObject(dc, ob); SelectObject(dc, op);
        DeleteObject(wb); DeleteObject(wp);
        g.DrawImage(g_logoBmp, S(20), S(20), size - S(8), size - S(8));
    }
    SetBkMode(dc, TRANSPARENT);
    SelectObject(dc, fBodyBold);
    SetTextColor(dc, RGB(255,255,255));
    RECT t1{ S(92), S(24), sw - S(8), S(52) };
    DrawTextW(dc, L"A1 Decoration", -1, &t1, DT_LEFT | DT_SINGLELINE | DT_VCENTER);
    SelectObject(dc, fSmall);
    RECT t2{ S(92), S(52), sw - S(8), S(76) };
    DrawTextW(dc, L"Admin Panel", -1, &t2, DT_LEFT | DT_SINGLELINE | DT_VCENTER);
    // account block above sign out
    RECT a1{ S(16), rc.bottom - S(128), sw - S(12), rc.bottom - S(102) };
    SelectObject(dc, fBodyBold);
    DrawTextW(dc, displayName().c_str(), -1, &a1, DT_LEFT | DT_SINGLELINE | DT_VCENTER | DT_END_ELLIPSIS);
    RECT a2{ S(16), rc.bottom - S(102), sw - S(12), rc.bottom - S(78) };
    SelectObject(dc, fSmall);
    wstring sub = accountTypeText() + L" Account";
    DrawTextW(dc, sub.c_str(), -1, &a2, DT_LEFT | DT_SINGLELINE | DT_VCENTER);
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
    if (msg == WM_DESTROY) { if (d) { delete d->bmp; delete d; } return 0; }
    if (msg == WM_PAINT) {
        PAINTSTRUCT ps; HDC dc = BeginPaint(hwnd, &ps);
        RECT rc; GetClientRect(hwnd, &rc);
        FillRect(dc, &rc, g_brBg);
        HBRUSH b = CreateSolidBrush(P().soft);
        HPEN pen = CreatePen(PS_SOLID, std::max(1, S(1)), P().border);
        HGDIOBJ ob = SelectObject(dc, b), op = SelectObject(dc, pen);
        RoundRect(dc, rc.left, rc.top, rc.right - 1, rc.bottom - 1, S(16), S(16));
        SelectObject(dc, ob); SelectObject(dc, op);
        DeleteObject(b); DeleteObject(pen);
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
            wstring note = (d && !d->note.empty()) ? d->note : L"No photo";
            RECT tr = rc; InflateRect(&tr, -S(14), -S(10));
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
static DWORD WINAPI photoFetchThread(LPVOID param) {
    // param: heap wstring imageData (path or https URL); posts bitmap to editor
    std::unique_ptr<wstring> holder((wstring*)param);
    wstring img = *holder;
    HttpResult r;
    if (img.rfind(L"https://", 0) == 0) {
        size_t slash = img.find(L'/', 8);
        wstring host = img.substr(8, slash == wstring::npos ? wstring::npos : slash - 8);
        wstring path = slash == wstring::npos ? L"/" : img.substr(slash);
        r = httpRequest(L"GET", path, "", L"", host.c_str());
    } else if (!img.empty() && img[0] == L'/') {
        r = httpRequest(L"GET", img, "", L"");
    }
    Gdiplus::Bitmap* bmp = nullptr;
    if (r.status == 200 && !r.body.empty())
        bmp = bitmapFromBytes((BYTE*)r.body.data(), r.body.size());
    if (g_editor && g_editor->hwnd)
        PostMessageW(g_editor->hwnd, WM_PHOTO_READY, 0, (LPARAM)bmp);
    else delete bmp;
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
            EndPaint(hwnd, &ps);
            return 0;
        }
        case WM_PHOTO_READY:
            editorSetPhotoBitmap((Gdiplus::Bitmap*)lp);
            return 0;
        case WM_CTLCOLORBTN:
        case WM_CTLCOLORSTATIC: {
            HDC dc = (HDC)wp;
            SetBkMode(dc, TRANSPARENT);
            int id = GetDlgCtrlID((HWND)lp);
            SetTextColor(dc, id == ED_TITLE ? P().text : P().muted);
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
            if (di->CtlID == ED_SAVE)
                drawRoundButton(di->hDC, di->rcItem, pressed ? P().primaryDark : P().primary,
                                RGB(255,255,255), text, fBodyBold, P().bg);
            else if (di->CtlID == ED_DELETE)
                drawRoundButton(di->hDC, di->rcItem, P().card, P().red, text, fBodyBold, P().bg, true);
            else
                drawRoundButton(di->hDC, di->rcItem, pressed ? P().border : P().soft,
                                g_dark ? RGB(255,156,203) : P().primaryDark, text, fBodyBold, P().bg);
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
    auto ed = [&](const wchar_t* cls, const wchar_t* text, DWORD style, int id, HFONT font) {
        HWND c = CreateWindowExW(0, cls, text, WS_CHILD | WS_VISIBLE | style, 0, 0, 10, 10,
            hwnd, (HMENU)(INT_PTR)id, GetModuleHandleW(nullptr), nullptr);
        if (font) SendMessageW(c, WM_SETFONT, (WPARAM)font, TRUE);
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
    ed(L"STATIC", L"Category Folder *", SS_LEFT, ED_LBL_CATEGORY, fBodyBold);
    HWND catCombo = CreateWindowExW(0, L"COMBOBOX", L"",
        WS_CHILD | WS_VISIBLE | WS_TABSTOP | CBS_DROPDOWNLIST | WS_VSCROLL,
        0, 0, 10, 10, hwnd, (HMENU)ED_CATEGORY, GetModuleHandleW(nullptr), nullptr);
    SendMessageW(catCombo, WM_SETFONT, (WPARAM)fBody, TRUE);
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
        return c;
    };
    HWND oidEd = CreateWindowExW(WS_EX_CLIENTEDGE, L"EDIT", L"",
        WS_CHILD | WS_VISIBLE | WS_TABSTOP | ES_AUTOHSCROLL, 0, 0, 10, 10,
        hwnd, (HMENU)ED_ORDERID, GetModuleHandleW(nullptr), nullptr);
    SendMessageW(oidEd, WM_SETFONT, (WPARAM)fBody, TRUE);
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
    wstring body = L"{\"name\":\"" + jsonEscape(st->name) +
                   L"\",\"section\":\"" + st->section + L"\"}";
    st->res = httpRequest(L"POST", L"/api/admin/folders", wideToUtf8(body), g_token);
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
            EndPaint(hwnd, &ps);
            return 0;
        }
        case WM_CTLCOLORBTN:
        case WM_CTLCOLORSTATIC: {
            HDC dc = (HDC)wp;
            SetBkMode(dc, TRANSPARENT);
            int id = GetDlgCtrlID((HWND)lp);
            SetTextColor(dc, id == FD_TITLE ? P().text : (id == FD_ERROR ? P().red : P().muted));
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
            if (di->CtlID == FD_CREATE)
                drawRoundButton(di->hDC, di->rcItem,
                    disabled ? P().border : (pressed ? P().primaryDark : P().primary),
                    RGB(255,255,255), text, fBodyBold, P().bg);
            else
                drawRoundButton(di->hDC, di->rcItem, pressed ? P().border : P().soft,
                    g_dark ? RGB(255,156,203) : P().primaryDark, text, fBodyBold, P().bg);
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
        HWND c = CreateWindowExW(0, cls, text, WS_CHILD | WS_VISIBLE | style,
            S(cx), S(cy), S(cw2), S(ch), hwnd, (HMENU)(INT_PTR)id,
            GetModuleHandleW(nullptr), nullptr);
        if (font) SendMessageW(c, WM_SETFONT, (WPARAM)font, TRUE);
        return c;
    };
    fd(L"STATIC", L"Create New Folder", SS_LEFT, FD_TITLE, fHeading, 28, 22, 404, 34);
    fd(L"STATIC", L"Folder Name", SS_LEFT, FD_LBL_NAME, fBodyBold, 28, 70, 404, 20);
    HWND nameEd = CreateWindowExW(WS_EX_CLIENTEDGE, L"EDIT", L"",
        WS_CHILD | WS_VISIBLE | WS_TABSTOP | ES_AUTOHSCROLL, S(28), S(94), S(404), S(36),
        hwnd, (HMENU)FD_NAME, GetModuleHandleW(nullptr), nullptr);
    SendMessageW(nameEd, WM_SETFONT, (WPARAM)fBody, TRUE);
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
static const Product* selectedProduct(HWND lv) {
    int sel = ListView_GetNextItem(lv, -1, LVNI_SELECTED);
    if (sel < 0) return nullptr;
    LVITEMW item{}; item.mask = LVIF_PARAM; item.iItem = sel;
    if (!ListView_GetItem(lv, &item)) return nullptr;
    for (auto& p : g_products) if (p.id == (long long)item.lParam) return &p;
    return nullptr;
}
static void createControls(HWND hwnd) {
    // login
    mk(hwnd, L"A1Panel", L"", 0, ID_LOGIN_CARD, nullptr);
    if (PanelData* pd = (PanelData*)GetWindowLongPtrW(ctl(ID_LOGIN_CARD), GWLP_USERDATA)) pd->logo = true;
    HWND title = mkStatic(hwnd, L"A1 Decoration", ID_LOGIN_TITLE, fTitle, SS_CENTER);
    (void)title;
    mkStatic(hwnd, L"Admin Panel", ID_LOGIN_SUB, fBody, SS_CENTER);
    mkStatic(hwnd, L"Username", ID_LOGIN_LBL_USER, fBodyBold);
    mkEdit(hwnd, ID_LOGIN_USER);
    mkStatic(hwnd, L"Password", ID_LOGIN_LBL_PASS, fBodyBold);
    mkEdit(hwnd, ID_LOGIN_PASS, ES_PASSWORD);
    mk(hwnd, L"BUTTON", L"Show password", BS_AUTOCHECKBOX | WS_TABSTOP, ID_LOGIN_SHOW, fBody);
    mk(hwnd, L"BUTTON", L"Remember me", BS_AUTOCHECKBOX | WS_TABSTOP, ID_LOGIN_REMEMBER, fBody);
    mkStatic(hwnd, L"", ID_LOGIN_ERROR, fBodyBold);
    mkButton(hwnd, L"Sign In", ID_LOGIN_BTN);
    mkStatic(hwnd, L"a1decor.pages.dev", ID_LOGIN_FOOTER, fSmall, SS_CENTER);
    SendMessageW(ctl(ID_LOGIN_USER), EM_SETCUEBANNER, TRUE, (LPARAM)L"Admin username");
    SendMessageW(ctl(ID_LOGIN_PASS), EM_SETCUEBANNER, TRUE, (LPARAM)L"Password");
    // sidebar nav
    mkButton(hwnd, L"Dashboard", ID_NAV_DASH);
    mkButton(hwnd, L"Products", ID_NAV_PRODUCTS);
    mkButton(hwnd, L"Folders", ID_NAV_FOLDERS);
    mkButton(hwnd, L"Customers", ID_NAV_CUSTOMERS);
    mkButton(hwnd, L"Settings", ID_NAV_SETTINGS);
    mkButton(hwnd, L"Sign Out", ID_SIGNOUT);
    mkButton(hwnd, L"Refresh", ID_REFRESH);
    mkStatic(hwnd, L"", ID_STATUS, fSmall);
    // dashboard
    mkStatic(hwnd, L"Store Dashboard", ID_DASH_HEADING, fHeading);
    mkStatic(hwnd, L"", ID_DASH_SUB, fBody);
    int statIds[] = { ID_STAT_0, ID_STAT_1, ID_STAT_2, ID_STAT_3, ID_STAT_4, ID_STAT_5 };
    for (int id : statIds) mk(hwnd, L"A1Panel", L"", 0, id, nullptr);
    mkStatic(hwnd, L"", ID_DASH_WARN, fBodyBold);
    mkButton(hwnd, L"Low Stock", ID_DASH_LOW);
    mkButton(hwnd, L"Out of Stock", ID_DASH_OUT);
    mkButton(hwnd, L"+  Add New Product", ID_DASH_ADD);
    mkStatic(hwnd, L"Recent Products", ID_DASH_RECENT_LABEL, fBodyBold);
    // products
    mkStatic(hwnd, L"Products", ID_PROD_HEADING, fHeading);
    mkEdit(hwnd, ID_PROD_SEARCH);
    SendMessageW(ctl(ID_PROD_SEARCH), EM_SETCUEBANNER, TRUE, (LPARAM)L"Search products or Order ID");
    HWND section = mk(hwnd, L"COMBOBOX", L"", CBS_DROPDOWNLIST | WS_TABSTOP | WS_VSCROLL, ID_PROD_SECTION, fBody);
    SendMessageW(section, CB_ADDSTRING, 0, (LPARAM)L"All");
    SendMessageW(section, CB_ADDSTRING, 0, (LPARAM)L"Products");
    SendMessageW(section, CB_ADDSTRING, 0, (LPARAM)L"Decoration");
    SendMessageW(section, CB_SETCURSEL, 0, 0);
    HWND cat = mk(hwnd, L"COMBOBOX", L"", CBS_DROPDOWNLIST | WS_TABSTOP | WS_VSCROLL, ID_PROD_CATEGORY, fBody);
    SendMessageW(cat, CB_ADDSTRING, 0, (LPARAM)L"All Categories");
    SendMessageW(cat, CB_SETCURSEL, 0, 0);
    mkButton(hwnd, L"+  Add New Product", ID_PROD_ADD);
    mkButton(hwnd, L"Edit Product", ID_PROD_EDIT);
    mkButton(hwnd, L"Delete", ID_PROD_DELETE);
    mkStatic(hwnd, L"", ID_PROD_COUNT, fBody);
    mkButton(hwnd, L"Show All Products", ID_PROD_STOCK_CLEAR);
    // folders / customers
    mkStatic(hwnd, L"Category Folders", ID_FOLDER_HEADING, fHeading);
    mkStatic(hwnd, L"Double-click a folder to manage only the products inside it.", ID_FOLDER_SUB, fBody);
    mkButton(hwnd, L"+  Add New Folder", ID_FOLDER_ADD);
    mkButton(hwnd, L"Delete Folder", ID_FOLDER_DELETE);
    mkStatic(hwnd, L"Customers", ID_CUST_HEADING, fHeading);
    mkStatic(hwnd, L"", ID_CUST_SUB, fBody);
    mkButton(hwnd, L"WhatsApp Customer", ID_CUST_WHATSAPP);
    mk(hwnd, L"A1Panel", L"", 0, ID_CUST_MONTH_CARD, nullptr);
    mkStatic(hwnd, L"Monthly Logins", ID_CUST_MONTH_TITLE, fBodyBold);
    mkStatic(hwnd, L"Website customer sign-ins and new registrations for the selected month.", ID_CUST_MONTH_SUB, fBody);
    mkButton(hwnd, L"This Month", ID_CUST_MONTH_THIS);
    mkButton(hwnd, L"Previous Month", ID_CUST_MONTH_PREV);
    mkStatic(hwnd, L"", ID_CUST_MONTH_HEADING, fHeading);
    mkStatic(hwnd, L"", ID_CUST_MONTH_DETAILS, fBody);
    // settings
    mkStatic(hwnd, L"Settings", ID_SET_HEADING, fHeading);
    mk(hwnd, L"A1Panel", L"", 0, ID_SET_CARD, nullptr);
    mkStatic(hwnd, L"", ID_SET_NAME, fHeading);
    mkStatic(hwnd, L"", ID_SET_TYPE, fBody);
    mkStatic(hwnd, L"", ID_SET_DETAILS, fBody);
    mkStatic(hwnd, L"Dark Mode", ID_SET_LBL_DARK, fBodyBold);
    mk(hwnd, L"BUTTON", L"On", BS_AUTOCHECKBOX | WS_TABSTOP, ID_SET_DARK, fBody);
    mkButton(hwnd, L"Open Live Store", ID_SET_STORE);
    mkButton(hwnd, L"Refresh Data", ID_SET_REFRESH);
    mkButton(hwnd, L"Sign Out", ID_SET_SIGNOUT);
    mk(hwnd, L"A1Panel", L"", 0, ID_SET_PASS_CARD, nullptr);
    mkStatic(hwnd, L"Change Password", ID_SET_PASS_TITLE, fBodyBold);
    mkStatic(hwnd, L"Owner can change their own password here.", ID_SET_PASS_SUB, fBody);
    mkStatic(hwnd, L"Current Password", ID_SET_PASS_LBL_CUR, fBodyBold);
    mkEdit(hwnd, ID_SET_PASS_CUR, ES_PASSWORD);
    mkStatic(hwnd, L"New Password (at least 6 characters)", ID_SET_PASS_LBL_NEW, fBodyBold);
    mkEdit(hwnd, ID_SET_PASS_NEW, ES_PASSWORD);
    mkStatic(hwnd, L"Confirm New Password", ID_SET_PASS_LBL_CONFIRM, fBodyBold);
    mkEdit(hwnd, ID_SET_PASS_CONFIRM, ES_PASSWORD);
    mkStatic(hwnd, L"", ID_SET_PASS_MSG, fBodyBold);
    mkButton(hwnd, L"Change Password", ID_SET_PASS_BTN);
    mkStatic(hwnd, L"", ID_SET_VERSION, fSmall);
    setText(ID_SET_VERSION, kVersionText);
    // listviews
    auto makeList = [&](int id, const vector<std::pair<const wchar_t*, int>>& cols) {
        HWND lv = CreateWindowExW(0, WC_LISTVIEWW, L"",
            WS_CHILD | WS_TABSTOP | LVS_REPORT | LVS_SINGLESEL | LVS_SHOWSELALWAYS,
            0, 0, 10, 10, hwnd, (HMENU)(INT_PTR)id, GetModuleHandleW(nullptr), nullptr);
        SendMessageW(lv, WM_SETFONT, (WPARAM)fBody, TRUE);
        styleList(lv);
        for (size_t i = 0; i < cols.size(); i++) {
            LVCOLUMNW col{};
            col.mask = LVCF_TEXT | LVCF_WIDTH;
            col.pszText = (LPWSTR)cols[i].first;
            col.cx = S(cols[i].second);
            ListView_InsertColumn(lv, (int)i, &col);
        }
        return lv;
    };
    vector<std::pair<const wchar_t*, int>> prodCols = {
        {L"Product", 300}, {L"Category", 170}, {L"Order ID", 110}, {L"Section", 110},
        {L"Price", 90}, {L"MRP", 90}, {L"Stock", 70}, {L"Status", 90} };
    makeList(ID_DASH_LIST, prodCols);
    makeList(ID_PROD_LIST, prodCols);
    makeList(ID_FOLDER_LIST, { {L"Folder", 420}, {L"Section", 160}, {L"Items", 140} });
    makeList(ID_CUST_LIST, { {L"Customer", 320}, {L"Mobile", 200}, {L"Joined", 160} });
}
static void applyThemeToControls() {
    rebuildBrushes();
    int lists[] = { ID_DASH_LIST, ID_PROD_LIST, ID_FOLDER_LIST, ID_CUST_LIST };
    for (int id : lists) styleList(ctl(id));
    InvalidateRect(g_main, nullptr, TRUE);
    EnumChildWindows(g_main, [](HWND child, LPARAM) -> BOOL {
        InvalidateRect(child, nullptr, TRUE);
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
                     id == ID_PROD_COUNT || id == ID_SET_TYPE || id == ID_SET_VERSION ||
                     id == ID_CUST_MONTH_SUB || id == ID_SET_PASS_SUB)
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
            if (isNavId(id)) {
                bool active = navTabForId(id) == g_tab;
                RECT wr; GetWindowRect(di->hwndItem, &wr);
                POINT pt{ wr.left, wr.top }; ScreenToClient(hwnd, &pt);
                RECT client; GetClientRect(hwnd, &client);
                double t = client.bottom ? (double)(pt.y + (wr.bottom - wr.top) / 2) / client.bottom : 0;
                COLORREF corner = lerpColor(P().sidebarTop, P().sidebarBottom, t);
                if (active)
                    drawRoundButton(di->hDC, di->rcItem, RGB(255,255,255), P().primaryDark, text, fNav, corner);
                else
                    drawRoundButton(di->hDC, di->rcItem, pressed ? lerpColor(corner, RGB(255,255,255), 0.25) : corner,
                                    RGB(255,255,255), text, fNav, corner);
                return TRUE;
            }
            if (id == ID_SIGNOUT) {
                RECT wr; GetWindowRect(di->hwndItem, &wr);
                POINT pt{ wr.left, wr.top }; ScreenToClient(hwnd, &pt);
                RECT client; GetClientRect(hwnd, &client);
                double t = client.bottom ? (double)(pt.y + (wr.bottom - wr.top) / 2) / client.bottom : 0;
                COLORREF corner = lerpColor(P().sidebarTop, P().sidebarBottom, t);
                drawRoundButton(di->hDC, di->rcItem, RGB(255,255,255), P().primaryDark, text, fBodyBold, corner);
                return TRUE;
            }
            bool onCard = id == ID_LOGIN_BTN || id == ID_CUST_MONTH_THIS ||
                          id == ID_CUST_MONTH_PREV || id == ID_SET_PASS_BTN;
            COLORREF corner = onCard ? P().card : P().bg;
            if (id == ID_DASH_LOW || id == ID_DASH_OUT) {
                bool low = id == ID_DASH_LOW;
                COLORREF fill = low ? (g_dark ? RGB(74,48,16) : RGB(255,243,224))
                                    : (g_dark ? RGB(74,22,22) : RGB(255,232,232));
                COLORREF tc = low ? (g_dark ? RGB(255,190,90) : RGB(180,95,0))
                                  : (g_dark ? RGB(255,140,130) : P().red);
                drawRoundButton(di->hDC, di->rcItem, pressed ? P().border : fill,
                                tc, text, fBodyBold, P().bg, true);
                return TRUE;
            }
            if (id == ID_CUST_MONTH_THIS || id == ID_CUST_MONTH_PREV) {
                bool active = (id == ID_CUST_MONTH_THIS) == (g_monthlyPeriod == 0);
                if (active)
                    drawRoundButton(di->hDC, di->rcItem, pressed ? P().primaryDark : P().primary,
                                    RGB(255,255,255), text, fBodyBold, corner);
                else
                    drawRoundButton(di->hDC, di->rcItem, pressed ? P().border : P().soft,
                                    g_dark ? RGB(255,156,203) : P().primaryDark, text, fBodyBold, corner);
                return TRUE;
            }
            if (id == ID_LOGIN_BTN || id == ID_DASH_ADD || id == ID_PROD_ADD || id == ID_SET_SIGNOUT ||
                id == ID_FOLDER_ADD || id == ID_SET_PASS_BTN)
                drawRoundButton(di->hDC, di->rcItem,
                    disabled ? P().border : (pressed ? P().primaryDark : P().primary),
                    RGB(255,255,255), text, fBodyBold, corner);
            else if (id == ID_PROD_DELETE || id == ID_FOLDER_DELETE)
                drawRoundButton(di->hDC, di->rcItem, P().card, disabled ? P().muted : P().red,
                                text, fBodyBold, corner, true);
            else
                drawRoundButton(di->hDC, di->rcItem,
                    disabled ? P().soft : (pressed ? P().border : P().soft),
                    disabled ? P().muted : (g_dark ? RGB(255,156,203) : P().primaryDark),
                    text, fBodyBold, corner);
            return TRUE;
        }
        case WM_NOTIFY: {
            auto* hdr = (NMHDR*)lp;
            if (hdr->code == NM_DBLCLK) {
                if (hdr->idFrom == ID_PROD_LIST || hdr->idFrom == ID_DASH_LIST) {
                    if (const Product* p = selectedProduct(hdr->hwndFrom)) {
                        Product copy = *p;
                        openEditor(&copy);
                    }
                } else if (hdr->idFrom == ID_FOLDER_LIST) {
                    int sel = ListView_GetNextItem(hdr->hwndFrom, -1, LVNI_SELECTED);
                    if (sel >= 0 && sel < (int)g_categories.size()) {
                        g_categoryFilter = g_categories[sel].name;
                        g_stockFilter = 0;
                        HWND combo = ctl(ID_PROD_CATEGORY);
                        int idx = (int)SendMessageW(combo, CB_FINDSTRINGEXACT, -1,
                                                    (LPARAM)g_categoryFilter.c_str());
                        SendMessageW(combo, CB_SETCURSEL, idx >= 0 ? idx : 0, 0);
                        g_tab = 1;
                        applyTab();
                    }
                }
            } else if (hdr->code == NM_CUSTOMDRAW &&
                       (hdr->idFrom == ID_PROD_LIST || hdr->idFrom == ID_DASH_LIST)) {
                auto* cd = (NMLVCUSTOMDRAW*)lp;
                if (cd->nmcd.dwDrawStage == CDDS_PREPAINT) return CDRF_NOTIFYITEMDRAW;
                if (cd->nmcd.dwDrawStage == CDDS_ITEMPREPAINT) return CDRF_NOTIFYSUBITEMDRAW;
                if (cd->nmcd.dwDrawStage == (CDDS_ITEMPREPAINT | CDDS_SUBITEM)) {
                    if (cd->iSubItem == 3) { // Section badge column
                        wchar_t buf[64] = L"";
                        ListView_GetItemText(hdr->hwndFrom, (int)cd->nmcd.dwItemSpec, 3, buf, 64);
                        cd->clrText = wcscmp(buf, L"Decoration") == 0
                            ? (g_dark ? RGB(255,156,203) : P().primaryDark) : P().muted;
                    } else if (cd->iSubItem == 7) { // Status
                        wchar_t buf[64] = L"";
                        ListView_GetItemText(hdr->hwndFrom, (int)cd->nmcd.dwItemSpec, 7, buf, 64);
                        cd->clrText = wcscmp(buf, L"Active") == 0 ? P().green : P().red;
                    } else if (cd->iSubItem == 4) { // Price
                        cd->clrText = g_dark ? RGB(255,156,203) : P().primaryDark;
                    } else {
                        cd->clrText = P().text;
                    }
                    cd->clrTextBk = P().card;
                    return CDRF_NEWFONT;
                }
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
                bool show = SendMessageW(ctl(ID_LOGIN_SHOW), BM_GETCHECK, 0, 0) == BST_CHECKED;
                SendMessageW(ctl(ID_LOGIN_PASS), EM_SETPASSWORDCHAR, show ? 0 : L'\u25CF', 0);
                InvalidateRect(ctl(ID_LOGIN_PASS), nullptr, TRUE);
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
                        setText(ID_SET_PASS_MSG, L"");
                        setBusy(true, L"Changing password...");
                        Job* job = new Job(); job->kind = JOB_CHANGE_PASSWORD;
                        wstring body = L"{\"current_password\":\"" + jsonEscape(cur) +
                                       L"\",\"new_password\":\"" + jsonEscape(next) + L"\"}";
                        job->bodyUtf8 = wideToUtf8(body);
                        startJob(job);
                    }
                    InvalidateRect(ctl(ID_SET_PASS_MSG), nullptr, TRUE);
                }
            } else if (id == ID_DASH_ADD || id == ID_PROD_ADD) openEditor(nullptr);
            else if (id == ID_PROD_EDIT) {
                if (const Product* p = selectedProduct(ctl(ID_PROD_LIST))) {
                    Product copy = *p; openEditor(&copy);
                } else setText(ID_STATUS, L"Select a product first, then tap Edit Product.");
            } else if (id == ID_PROD_DELETE) {
                if (const Product* p = selectedProduct(ctl(ID_PROD_LIST))) {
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
            } else if (id == ID_PROD_CATEGORY && code == CBN_SELCHANGE) {
                int sel = (int)SendMessageW(ctl(ID_PROD_CATEGORY), CB_GETCURSEL, 0, 0);
                g_categoryFilter = (sel > 0 && sel - 1 < (int)g_categories.size())
                    ? g_categories[sel - 1].name : L"";
                fillProducts();
            } else if (id == ID_FOLDER_ADD) {
                openFolderDialog(hwnd, false, L"product");
            } else if (id == ID_FOLDER_DELETE) {
                HWND lv = ctl(ID_FOLDER_LIST);
                int sel = ListView_GetNextItem(lv, -1, LVNI_SELECTED);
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
                            setBusy(true, L"Deleting folder...");
                            Job* job = new Job(); job->kind = JOB_FOLDER_DELETE;
                            job->folderId = cat.id; job->folderName = cat.name;
                            startJob(job);
                        }
                    }
                }
            } else if (id == ID_CUST_WHATSAPP) {
                HWND lv = ctl(ID_CUST_LIST);
                int sel = ListView_GetNextItem(lv, -1, LVNI_SELECTED);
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
                g_dark = SendMessageW(ctl(ID_SET_DARK), BM_GETCHECK, 0, 0) == BST_CHECKED;
                regSetDword(L"Dark", g_dark ? 1 : 0);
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
    INITCOMMONCONTROLSEX icc{ sizeof(icc), ICC_LISTVIEW_CLASSES | ICC_STANDARD_CLASSES };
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
    wc.lpfnWndProc = mainProc;
    wc.hInstance = inst;
    wc.hCursor = LoadCursorW(nullptr, IDC_ARROW);
    wc.hIcon = LoadIconW(inst, MAKEINTRESOURCEW(1));
    wc.hbrBackground = (HBRUSH)(COLOR_WINDOW + 1);
    wc.lpszClassName = L"A1Main";
    RegisterClassW(&wc);
    WNDCLASSW panel{}; panel.lpfnWndProc = panelProc; panel.hInstance = inst;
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
        WS_OVERLAPPEDWINDOW, x, y, w, h, nullptr, nullptr, inst, nullptr);
    if (!hwnd) return 1;
    ShowWindow(hwnd, showCmd);
    UpdateWindow(hwnd);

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

    MSG msg;
    while (GetMessageW(&msg, nullptr, 0, 0) > 0) {
        if (!IsDialogMessageW(g_main, &msg)) {
            TranslateMessage(&msg);
            DispatchMessageW(&msg);
        }
    }
    delete g_logoBmp;
    Gdiplus::GdiplusShutdown(g_gdiplus);
    return (int)msg.wParam;
}
