#ifndef UNICODE
#define UNICODE
#endif
#ifndef _UNICODE
#define _UNICODE
#endif
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <shellapi.h>
#include <winsock2.h>
#include <ws2tcpip.h>
#include <stdio.h>
#include <wchar.h>

#define ARCH_SDR_NAME L"ARCH-SDR"
#define REMOTE_HOST L"mlcia.cn"
#define LOCAL_HOST  L"192.168.7.16"
#define WEB_PORT    8073

static int tcp_reachable(const wchar_t *host, int port, int timeout_ms)
{
    WSADATA wsa;
    if (WSAStartup(MAKEWORD(2, 2), &wsa) != 0) return 0;

    wchar_t service[16];
    _snwprintf(service, 16, L"%d", port);
    ADDRINFOW hints;
    ZeroMemory(&hints, sizeof(hints));
    hints.ai_family = AF_UNSPEC;
    hints.ai_socktype = SOCK_STREAM;
    hints.ai_protocol = IPPROTO_TCP;

    ADDRINFOW *result = NULL;
    int ok = 0;
    if (GetAddrInfoW(host, service, &hints, &result) == 0) {
        for (ADDRINFOW *ai = result; ai && !ok; ai = ai->ai_next) {
            SOCKET s = socket(ai->ai_family, ai->ai_socktype, ai->ai_protocol);
            if (s == INVALID_SOCKET) continue;

            u_long nonblocking = 1;
            ioctlsocket(s, FIONBIO, &nonblocking);
            int rc = connect(s, ai->ai_addr, (int)ai->ai_addrlen);
            if (rc == SOCKET_ERROR && WSAGetLastError() == WSAEWOULDBLOCK) {
                fd_set writeSet;
                FD_ZERO(&writeSet);
                FD_SET(s, &writeSet);
                struct timeval tv;
                tv.tv_sec = timeout_ms / 1000;
                tv.tv_usec = (timeout_ms % 1000) * 1000;
                rc = select(0, NULL, &writeSet, NULL, &tv);
                if (rc > 0) {
                    int err = 0;
                    int len = sizeof(err);
                    if (getsockopt(s, SOL_SOCKET, SO_ERROR, (char *)&err, &len) == 0 && err == 0)
                        ok = 1;
                }
            } else if (rc == 0) {
                ok = 1;
            }
            closesocket(s);
        }
    }
    if (result) FreeAddrInfoW(result);
    WSACleanup();
    return ok;
}

static BOOL file_exists(const wchar_t *path)
{
    DWORD attrs = GetFileAttributesW(path);
    return attrs != INVALID_FILE_ATTRIBUTES && !(attrs & FILE_ATTRIBUTE_DIRECTORY);
}

static BOOL launch_browser_app(const wchar_t *url)
{
    static const wchar_t *candidates[] = {
        L"C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe",
        L"C:\\Program Files\\Microsoft\\Edge\\Application\\msedge.exe",
        L"C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe",
        L"C:\\Program Files (x86)\\Google\\Chrome\\Application\\chrome.exe"
    };

    const wchar_t *browser = NULL;
    for (int i = 0; i < (int)(sizeof(candidates) / sizeof(candidates[0])); ++i) {
        if (file_exists(candidates[i])) { browser = candidates[i]; break; }
    }
    if (!browser) {
        HINSTANCE h = ShellExecuteW(NULL, L"open", url, NULL, NULL, SW_SHOWNORMAL);
        return (INT_PTR)h > 32;
    }

    wchar_t localAppData[MAX_PATH] = L"";
    GetEnvironmentVariableW(L"LOCALAPPDATA", localAppData, MAX_PATH);
    wchar_t profile[MAX_PATH];
    _snwprintf(profile, MAX_PATH, L"%ls\\ARCH-SDR\\BrowserProfile", localAppData);

    wchar_t args[2048];
    _snwprintf(args, 2048,
        L"--app=\"%ls\" --start-maximized --no-first-run --user-data-dir=\"%ls\"",
        url, profile);

    HINSTANCE h = ShellExecuteW(NULL, L"open", browser, args, NULL, SW_SHOWNORMAL);
    return (INT_PTR)h > 32;
}

int WINAPI wWinMain(HINSTANCE instance, HINSTANCE previous, PWSTR commandLine, int show)
{
    (void)instance;
    (void)previous;
    (void)commandLine;
    (void)show;

    const wchar_t *host = REMOTE_HOST;
    wchar_t url[256];

    if (!tcp_reachable(REMOTE_HOST, WEB_PORT, 1600)) {
        if (tcp_reachable(LOCAL_HOST, WEB_PORT, 650)) {
            host = LOCAL_HOST;
        } else {
            MessageBoxW(NULL,
                L"无法连接 ARCH-SDR 服务器。\n\n"
                L"已尝试：\n"
                L"  http://mlcia.cn:8073/\n"
                L"  http://192.168.7.16:8073/\n\n"
                L"请检查树莓派、OpenWebRX+ 服务和路由器 8073 端口映射。\n"
                L"现在仍将打开远程地址。",
                L"ARCH-SDR", MB_OK | MB_ICONWARNING);
        }
    }

    _snwprintf(url, 256, L"http://%ls:%d/", host, WEB_PORT);
    if (!launch_browser_app(url)) {
        MessageBoxW(NULL, L"无法启动浏览器。请确认已安装 Microsoft Edge 或 Google Chrome。",
                    L"ARCH-SDR", MB_OK | MB_ICONERROR);
        return 1;
    }
    return 0;
}
