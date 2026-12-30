"""Zero-dependency Windows system tray (Shell_NotifyIconW) and HKCU auto-start."""

from __future__ import annotations

import sys
import threading
import webbrowser
from pathlib import Path

RUN_KEY_PATH = r"Software\Microsoft\Windows\CurrentVersion\Run"
RUN_VALUE_NAME = "RelaxWakeOnLan"

_WM_APP = 0x8000
_WM_TRAY = _WM_APP + 20
_WM_COMMAND = 0x0111
_WM_DESTROY = 0x0002
_WM_LBUTTONDBLCLK = 0x0203
_WM_RBUTTONUP = 0x0205
_WM_LBUTTONUP = 0x0202

_NIM_ADD = 0x00000000
_NIM_DELETE = 0x00000002
_NIF_MESSAGE = 0x00000001
_NIF_ICON = 0x00000002
_NIF_TIP = 0x00000004

_MF_STRING = 0x00000000
_MF_CHECKED = 0x00000008
_MF_SEPARATOR = 0x00000800
_TPM_LEFTALIGN = 0x0000
_TPM_BOTTOMALIGN = 0x0020
_TPM_RIGHTBUTTON = 0x0002
_IDI_APPLICATION = 32512

_CMD_OPEN = 1001
_CMD_BROWSER = 1002
_CMD_AUTOSTART = 1003
_CMD_QUIT = 1004


def build_autostart_command() -> str:
    if getattr(sys, "frozen", False):
        return f'"{Path(sys.executable).resolve()}" --start-minimized'
    exe = Path(sys.executable).resolve()
    pythonw = exe.with_name("pythonw.exe")
    runner = pythonw if pythonw.exists() else exe
    return f'"{runner}" -m desktop.windows_app --start-minimized'


def get_autostart(reg_module=None) -> bool:
    if reg_module is None:
        if sys.platform != "win32":
            return False
        import winreg as reg_module
    try:
        with reg_module.OpenKey(reg_module.HKEY_CURRENT_USER, RUN_KEY_PATH, 0, reg_module.KEY_READ) as key:
            val, _ = reg_module.QueryValueEx(key, RUN_VALUE_NAME)
            return bool(val)
    except OSError:
        return False


def set_autostart(enabled: bool, reg_module=None) -> bool:
    if reg_module is None:
        if sys.platform != "win32":
            return False
        import winreg as reg_module
    try:
        with reg_module.CreateKey(reg_module.HKEY_CURRENT_USER, RUN_KEY_PATH) as key:
            if enabled:
                reg_module.SetValueEx(key, RUN_VALUE_NAME, 0, reg_module.REG_SZ, build_autostart_command())
            else:
                try:
                    reg_module.DeleteValue(key, RUN_VALUE_NAME)
                except FileNotFoundError:
                    pass
        return True
    except OSError:
        return False


if sys.platform == "win32":
    import ctypes
    from ctypes import wintypes

    _WNDPROC = ctypes.WINFUNCTYPE(ctypes.c_ssize_t, wintypes.HWND, wintypes.UINT,
                                wintypes.WPARAM, wintypes.LPARAM)

    class _NOTIFYICONDATAW(ctypes.Structure):
        _fields_ = [
            ("cbSize", wintypes.DWORD),
            ("hWnd", wintypes.HWND),
            ("uID", wintypes.UINT),
            ("uFlags", wintypes.UINT),
            ("uCallbackMessage", wintypes.UINT),
            ("hIcon", wintypes.HICON),
            ("szTip", wintypes.WCHAR * 128),
            ("dwState", wintypes.DWORD),
            ("dwStateMask", wintypes.DWORD),
            ("szInfo", wintypes.WCHAR * 256),
            ("uTimeoutOrVersion", wintypes.UINT),
            ("szInfoTitle", wintypes.WCHAR * 64),
            ("dwInfoFlags", wintypes.DWORD),
        ]

    class _WNDCLASSW(ctypes.Structure):
        _fields_ = [
            ("style", wintypes.UINT),
            ("lpfnWndProc", _WNDPROC),
            ("cbClsExtra", ctypes.c_int),
            ("cbWndExtra", ctypes.c_int),
            ("hInstance", wintypes.HINSTANCE),
            ("hIcon", wintypes.HICON),
            ("hCursor", wintypes.HANDLE),
            ("hbrBackground", wintypes.HANDLE),
            ("lpszMenuName", wintypes.LPCWSTR),
            ("lpszClassName", wintypes.LPCWSTR),
        ]


class SystemTray:
    """Background Win32 notification icon keeping Relax WakeOnLan alive when window hides."""

    def __init__(self, url: str, on_show, on_quit, tooltip: str = "轻醒 · Relax WakeOnLan"):
        self.url = url
        self.on_show = on_show
        self.on_quit = on_quit
        self.tooltip = tooltip[:127]
        self._thread: threading.Thread | None = None
        self._hwnd = None
        self._ready = threading.Event()
        self._stopped = threading.Event()
        self._wndproc_ref = None

    def start(self) -> bool:
        if sys.platform != "win32":
            return False
        self._thread = threading.Thread(target=self._run, name="RelaxWoLTray", daemon=True)
        self._thread.start()
        self._ready.wait(timeout=3)
        return self._hwnd is not None

    def stop(self):
        if self._stopped.is_set():
            return
        self._stopped.set()
        if sys.platform == "win32" and self._hwnd:
            try:
                ctypes.windll.user32.PostMessageW(self._hwnd, _WM_DESTROY, 0, 0)
            except OSError:
                pass
        if self._thread and self._thread.is_alive():
            self._thread.join(timeout=2)

    def _run(self):
        user32 = ctypes.windll.user32
        shell32 = ctypes.windll.shell32
        kernel32 = ctypes.windll.kernel32

        user32.DefWindowProcW.argtypes = [wintypes.HWND, wintypes.UINT, wintypes.WPARAM, wintypes.LPARAM]
        user32.DefWindowProcW.restype = ctypes.c_ssize_t

        def wndproc(hwnd, msg, wparam, lparam):
            if msg == _WM_TRAY:
                if lparam in (_WM_LBUTTONDBLCLK, _WM_LBUTTONUP):
                    self.on_show()
                elif lparam == _WM_RBUTTONUP:
                    self._show_menu(hwnd)
                return 0
            if msg == _WM_COMMAND:
                cmd = wparam & 0xFFFF
                if cmd == _CMD_OPEN:
                    self.on_show()
                elif cmd == _CMD_BROWSER:
                    webbrowser.open(self.url)
                elif cmd == _CMD_AUTOSTART:
                    set_autostart(not get_autostart())
                elif cmd == _CMD_QUIT:
                    self.on_quit()
                return 0
            if msg == _WM_DESTROY:
                nid = _NOTIFYICONDATAW(cbSize=ctypes.sizeof(_NOTIFYICONDATAW), hWnd=hwnd, uID=1)
                shell32.Shell_NotifyIconW(_NIM_DELETE, ctypes.byref(nid))
                user32.PostQuitMessage(0)
                return 0
            return user32.DefWindowProcW(hwnd, msg, wparam, lparam)

        self._wndproc_ref = _WNDPROC(wndproc)
        hinst = kernel32.GetModuleHandleW(None)
        cls_name = f"RelaxWakeOnLanTray_{id(self)}"
        wc = _WNDCLASSW(lpfnWndProc=self._wndproc_ref, hInstance=hinst, lpszClassName=cls_name)
        user32.RegisterClassW(ctypes.byref(wc))

        hwnd = user32.CreateWindowExW(0, cls_name, self.tooltip, 0, 0, 0, 0, 0, 0, 0, hinst, 0)
        if not hwnd:
            self._ready.set()
            return
        self._hwnd = hwnd

        icon = None
        if getattr(sys, "frozen", False):
            icon = shell32.ExtractIconW(hinst, sys.executable, 0)
            if icon in (0, 1):
                icon = None
        if not icon:
            icon = user32.LoadIconW(None, _IDI_APPLICATION)

        nid = _NOTIFYICONDATAW(
            cbSize=ctypes.sizeof(_NOTIFYICONDATAW),
            hWnd=hwnd,
            uID=1,
            uFlags=_NIF_MESSAGE | _NIF_ICON | _NIF_TIP,
            uCallbackMessage=_WM_TRAY,
            hIcon=icon,
            szTip=self.tooltip,
        )
        shell32.Shell_NotifyIconW(_NIM_ADD, ctypes.byref(nid))
        self._ready.set()

        msg = wintypes.MSG()
        while user32.GetMessageW(ctypes.byref(msg), 0, 0, 0) > 0:
            user32.TranslateMessage(ctypes.byref(msg))
            user32.DispatchMessageW(ctypes.byref(msg))

    def _show_menu(self, hwnd):
        user32 = ctypes.windll.user32
        menu = user32.CreatePopupMenu()
        user32.AppendMenuW(menu, _MF_STRING, _CMD_OPEN, "显示主窗口 / Open Window")
        user32.AppendMenuW(menu, _MF_STRING, _CMD_BROWSER, "浏览器打开 WebUI / Open WebUI")
        autostart_flags = _MF_STRING | (_MF_CHECKED if get_autostart() else 0)
        user32.AppendMenuW(menu, autostart_flags, _CMD_AUTOSTART, "开机自启 / Start with Windows")
        user32.AppendMenuW(menu, _MF_SEPARATOR, 0, None)
        user32.AppendMenuW(menu, _MF_STRING, _CMD_QUIT, "彻底退出 / Quit")

        pt = wintypes.POINT()
        user32.GetCursorPos(ctypes.byref(pt))
        user32.SetForegroundWindow(hwnd)
        user32.TrackPopupMenu(menu, _TPM_LEFTALIGN | _TPM_BOTTOMALIGN | _TPM_RIGHTBUTTON, pt.x, pt.y, 0, hwnd, None)
        user32.PostMessageW(hwnd, 0, 0, 0)
        user32.DestroyMenu(menu)
