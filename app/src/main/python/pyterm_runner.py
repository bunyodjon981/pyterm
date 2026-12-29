import ctypes
import importlib
import json
import os
import queue
import re
import runpy
import shutil
import sys
import threading
import traceback
import urllib.error
import urllib.request
import zipfile
from io import BytesIO

_thread_local = threading.local()
_active_threads = {}
_active_queues = {}
_active_lock = threading.Lock()
_global_packages_dir = None
_global_workspace_dir = None
_terminal_cols = 52
_terminal_rows = 28


def _call_text_cb(cb, text):
    if cb is None:
        return
    try:
        if hasattr(cb, "onText"):
            cb.onText(text)
        else:
            cb(text)
    except Exception:
        pass


def _call_bool_cb(cb, flag):
    if cb is None:
        return
    try:
        if hasattr(cb, "onAwaiting"):
            cb.onAwaiting(bool(flag))
        else:
            cb(bool(flag))
    except Exception:
        pass


def _get_ssl_context():
    try:
        import ssl
        import certifi
        return ssl.create_default_context(cafile=certifi.where())
    except Exception:
        return None


class _JobStream:
    def __init__(self, is_stderr=False, default_cb=None):
        self.is_stderr = is_stderr
        self.default_cb = default_cb

    def write(self, text):
        if not text:
            return 0
        s = str(text)
        cb = getattr(_thread_local, "stderr_cb" if self.is_stderr else "stdout_cb", None)
        if cb is not None:
            _call_text_cb(cb, s)
        elif self.default_cb is not None:
            _call_text_cb(self.default_cb, s)
        return len(s)

    def flush(self):
        pass

    def isatty(self):
        return True


class _JobStdin:
    def readline(self, size=-1):
        job_id = getattr(_thread_local, "job_id", None)
        prompt_cb = getattr(_thread_local, "input_cb", None)
        _call_bool_cb(prompt_cb, True)
        q = None
        if job_id is not None:
            with _active_lock:
                q = _active_queues.get(job_id)
        if q is None:
            _call_bool_cb(prompt_cb, False)
            return "\n"
        try:
            line = q.get()
        finally:
            _call_bool_cb(prompt_cb, False)
        if line is None:
            raise KeyboardInterrupt("Process stopped")
        return line if line.endswith("\n") else line + "\n"

    def read(self, size=-1):
        return self.readline(size)


def _install_streams():
    if not isinstance(sys.stdout, _JobStream):
        sys.stdout = _JobStream(is_stderr=False)
    if not isinstance(sys.stderr, _JobStream):
        sys.stderr = _JobStream(is_stderr=True)
    if not isinstance(sys.stdin, _JobStdin):
        sys.stdin = _JobStdin()


def _get_safe_cwd():
    try:
        return os.getcwd()
    except Exception:
        return _global_workspace_dir or ""


def _call_shell_cb(cb, command):
    if cb is None:
        return 0
    try:
        if hasattr(cb, "execCommand"):
            return int(cb.execCommand(str(command), _get_safe_cwd()))
    except Exception:
        pass
    return 1


def _call_shell_capture_cb(cb, command):
    if cb is None:
        return ""
    try:
        if hasattr(cb, "execCommandCapture"):
            res = cb.execCommandCapture(str(command), _get_safe_cwd())
            return "" if res is None else str(res)
    except Exception:
        pass
    return ""


def _install_safe_os_hooks():
    """
    Prevent Python's os.system()/os.popen() from calling Bionic libc system()->posix_spawn(),
    which triggers ART libsigchain 'Setting SIGSEGV to SIG_DFL' native crash inside Android JVM.
    Instead, delegate safely to Kotlin's ProcessBuilder callback.
    """
    if getattr(os, "_pyterm_safe_system_installed", False):
        return

    def _safe_os_system(command):
        cmd_str = "" if command is None else str(command)
        stripped = cmd_str.strip().lower()
        if stripped in ("clear", "cls", "tput clear"):
            shell_cb = getattr(_thread_local, "shell_cb", None)
            if shell_cb is not None and hasattr(shell_cb, "onClearTerminal"):
                try:
                    shell_cb.onClearTerminal()
                except Exception:
                    pass
            return 0
        shell_cb = getattr(_thread_local, "shell_cb", None)
        if shell_cb is not None:
            return _call_shell_cb(shell_cb, cmd_str)
        # Fallback without invoking libc system()
        return 0

    class _SafePopenFile:
        def __init__(self, text):
            self._text = text
            self._pos = 0

        def read(self, size=-1):
            if size is None or size < 0:
                out = self._text[self._pos:]
                self._pos = len(self._text)
                return out
            out = self._text[self._pos:self._pos + size]
            self._pos += len(out)
            return out

        def readline(self):
            idx = self._text.find("\n", self._pos)
            if idx == -1:
                return self.read(-1)
            out = self._text[self._pos:idx + 1]
            self._pos = idx + 1
            return out

        def readlines(self):
            return self.read(-1).splitlines(True)

        def close(self):
            return None

        def __enter__(self):
            return self

        def __exit__(self, *args):
            return False

        def __iter__(self):
            return iter(self.readlines())

    def _safe_os_popen(command, mode="r", buffering=-1):
        cmd_str = "" if command is None else str(command)
        shell_cb = getattr(_thread_local, "shell_cb", None)
        output = _call_shell_capture_cb(shell_cb, cmd_str) if shell_cb is not None else ""
        return _SafePopenFile(output)

    os.system = _safe_os_system
    os.popen = _safe_os_popen
    os._pyterm_safe_system_installed = True


def _install_terminal_size_hooks():
    def _fake_get_terminal_size(*args, **kwargs):
        return os.terminal_size((max(24, int(_terminal_cols)), max(10, int(_terminal_rows))))

    os.get_terminal_size = _fake_get_terminal_size
    shutil.get_terminal_size = _fake_get_terminal_size
    os.environ["COLUMNS"] = str(max(24, int(_terminal_cols)))
    os.environ["LINES"] = str(max(10, int(_terminal_rows)))
    os.environ.setdefault("TERM", "xterm-256color")
    os.environ.setdefault("CLICOLOR", "1")


def set_terminal_size(cols, rows):
    global _terminal_cols, _terminal_rows
    try:
        _terminal_cols = max(24, min(200, int(cols)))
        _terminal_rows = max(10, min(120, int(rows)))
    except Exception:
        return
    os.environ["COLUMNS"] = str(_terminal_cols)
    os.environ["LINES"] = str(_terminal_rows)
    _install_terminal_size_hooks()


def init_environment(packages_dir, workspace_dir):
    global _global_packages_dir, _global_workspace_dir
    _global_packages_dir = packages_dir
    _global_workspace_dir = workspace_dir
    os.makedirs(packages_dir, exist_ok=True)
    os.makedirs(workspace_dir, exist_ok=True)
    reload_packages_path()
    _install_streams()
    _install_safe_os_hooks()
    _install_terminal_size_hooks()
    return sys.version


def reload_packages_path():
    if not _global_packages_dir:
        return
    os.makedirs(_global_packages_dir, exist_ok=True)
    try:
        import site
        site.addsitedir(_global_packages_dir)
    except Exception:
        pass
    if _global_packages_dir in sys.path:
        try:
            sys.path.remove(_global_packages_dir)
        except ValueError:
            pass
    sys.path.insert(0, _global_packages_dir)
    importlib.invalidate_caches()


def _register_job(job_id, stdout_cb, stderr_cb, input_cb, shell_cb=None):
    q = queue.Queue()
    tid = threading.get_ident()
    _thread_local.job_id = job_id
    _thread_local.stdout_cb = stdout_cb
    _thread_local.stderr_cb = stderr_cb
    _thread_local.input_cb = input_cb
    _thread_local.shell_cb = shell_cb
    with _active_lock:
        _active_threads[job_id] = tid
        _active_queues[job_id] = q


def _unregister_job(job_id):
    with _active_lock:
        _active_threads.pop(job_id, None)
        _active_queues.pop(job_id, None)
    _thread_local.job_id = None
    _thread_local.stdout_cb = None
    _thread_local.stderr_cb = None
    _thread_local.input_cb = None
    _thread_local.shell_cb = None


def send_input(job_id, text):
    with _active_lock:
        q = _active_queues.get(job_id)
    if q is not None:
        q.put(text)
        return True
    return False


def stop_job(job_id):
    with _active_lock:
        tid = _active_threads.get(job_id)
        q = _active_queues.get(job_id)
    if q is not None:
        q.put(None)
    if tid is None:
        return False
    res = ctypes.pythonapi.PyThreadState_SetAsyncExc(
        ctypes.c_long(tid), ctypes.py_object(KeyboardInterrupt)
    )
    if res > 1:
        ctypes.pythonapi.PyThreadState_SetAsyncExc(ctypes.c_long(tid), None)
        return False
    return res == 1


def _custom_input_fn(prompt=""):
    if prompt:
        sys.stdout.write(str(prompt))
        sys.stdout.flush()
    line = sys.stdin.readline()
    return line.rstrip("\r\n")


def run_script_file(job_id, script_path, cwd, args_list, stdout_cb, stderr_cb, input_cb, shell_cb=None):
    _install_streams()
    _install_safe_os_hooks()
    _register_job(job_id, stdout_cb, stderr_cb, input_cb, shell_cb)
    old_argv = sys.argv[:]
    old_cwd = None
    try:
        old_cwd = os.getcwd()
    except Exception:
        pass
    script_dir = os.path.dirname(os.path.abspath(script_path))
    inserted_dirs = []
    if _global_packages_dir and _global_packages_dir not in sys.path:
        sys.path.insert(0, _global_packages_dir)
        inserted_dirs.append(_global_packages_dir)
    if script_dir not in sys.path:
        sys.path.insert(0, script_dir)
        inserted_dirs.append(script_dir)
    try:
        if cwd and os.path.isdir(cwd):
            os.chdir(cwd)
        elif os.path.isdir(script_dir):
            os.chdir(script_dir)
        argv = [script_path]
        if args_list:
            argv.extend(list(args_list))
        sys.argv = argv
        with open(script_path, "r", encoding="utf-8", errors="replace") as f:
            source = f.read()
        code = compile(source, script_path, "exec")
        globs = {
            "__name__": "__main__",
            "__file__": script_path,
            "__package__": None,
            "__cached__": None,
            "input": _custom_input_fn,
        }
        exec(code, globs)
        return 0
    except KeyboardInterrupt:
        _call_text_cb(stderr_cb, "\n^C\n[Jarayon to‘xtatildi]\n")
        return 130
    except SystemExit as e:
        code = e.code
        if code is None:
            return 0
        if isinstance(code, int):
            return code
        _call_text_cb(stderr_cb, str(code) + "\n")
        return 1
    except Exception:
        tb = traceback.format_exc()
        _call_text_cb(stderr_cb, tb)
        return 1
    finally:
        sys.argv = old_argv
        if old_cwd and os.path.isdir(old_cwd):
            try:
                os.chdir(old_cwd)
            except Exception:
                pass
        if script_dir in sys.path and script_dir in inserted_dirs:
            try:
                sys.path.remove(script_dir)
            except ValueError:
                pass
        importlib.invalidate_caches()
        _unregister_job(job_id)


def run_inline_code(job_id, code_str, cwd, stdout_cb, stderr_cb, input_cb, shell_cb=None):
    _install_streams()
    _install_safe_os_hooks()
    _register_job(job_id, stdout_cb, stderr_cb, input_cb, shell_cb)
    old_cwd = None
    try:
        old_cwd = os.getcwd()
    except Exception:
        pass
    try:
        if cwd and os.path.isdir(cwd):
            os.chdir(cwd)
        if _global_packages_dir and _global_packages_dir not in sys.path:
            sys.path.insert(0, _global_packages_dir)
        code = compile(code_str, "<string>", "exec")
        globs = {
            "__name__": "__main__",
            "__file__": "<string>",
            "input": _custom_input_fn,
        }
        exec(code, globs)
        return 0
    except KeyboardInterrupt:
        _call_text_cb(stderr_cb, "\n^C\n[Jarayon to‘xtatildi]\n")
        return 130
    except SystemExit as e:
        return e.code if isinstance(e.code, int) else 0
    except Exception:
        _call_text_cb(stderr_cb, traceback.format_exc())
        return 1
    finally:
        if old_cwd and os.path.isdir(old_cwd):
            try:
                os.chdir(old_cwd)
            except Exception:
                pass
        _unregister_job(job_id)


def run_module(job_id, module_name, cwd, args_list, stdout_cb, stderr_cb, input_cb, shell_cb=None):
    _install_streams()
    _install_safe_os_hooks()
    _register_job(job_id, stdout_cb, stderr_cb, input_cb, shell_cb)
    old_argv = sys.argv[:]
    old_cwd = None
    try:
        old_cwd = os.getcwd()
    except Exception:
        pass
    try:
        if cwd and os.path.isdir(cwd):
            os.chdir(cwd)
        reload_packages_path()
        argv = [module_name]
        if args_list:
            argv.extend(list(args_list))
        sys.argv = argv
        runpy.run_module(module_name, run_name="__main__", alter_sys=True)
        return 0
    except KeyboardInterrupt:
        _call_text_cb(stderr_cb, "\n^C\n[Jarayon to‘xtatildi]\n")
        return 130
    except SystemExit as e:
        return e.code if isinstance(e.code, int) else 0
    except Exception:
        _call_text_cb(stderr_cb, traceback.format_exc())
        return 1
    finally:
        sys.argv = old_argv
        if old_cwd and os.path.isdir(old_cwd):
            try:
                os.chdir(old_cwd)
            except Exception:
                pass
        _unregister_job(job_id)


def run_entry_point(job_id, command_name, module_name, callable_name, cwd, args_list, stdout_cb, stderr_cb, input_cb, shell_cb=None):
    _install_streams()
    _install_safe_os_hooks()
    _register_job(job_id, stdout_cb, stderr_cb, input_cb, shell_cb)
    old_argv = sys.argv[:]
    old_cwd = None
    try:
        old_cwd = os.getcwd()
    except Exception:
        pass
    try:
        if cwd and os.path.isdir(cwd):
            os.chdir(cwd)
        reload_packages_path()
        import builtins
        builtins.input = _custom_input_fn
        argv = [command_name]
        if args_list:
            argv.extend(list(args_list))
        sys.argv = argv
        mod = importlib.import_module(module_name)
        target = mod
        if callable_name:
            for part in callable_name.split("."):
                target = getattr(target, part)
            res = target()
            if isinstance(res, int):
                return res
        return 0
    except KeyboardInterrupt:
        _call_text_cb(stderr_cb, "\n^C\n[Jarayon to‘xtatildi]\n")
        return 130
    except SystemExit as e:
        code = e.code
        if code is None:
            return 0
        if isinstance(code, int):
            return code
        _call_text_cb(stderr_cb, str(code) + "\n")
        return 1
    except Exception:
        _call_text_cb(stderr_cb, traceback.format_exc())
        return 1
    finally:
        sys.argv = old_argv
        if old_cwd and os.path.isdir(old_cwd):
            try:
                os.chdir(old_cwd)
            except Exception:
                pass
        _unregister_job(job_id)


def get_package_files_json(package_name):
    import importlib.util
    alias = {
        "pytelegrambotapi": "telebot",
        "beautifulsoup4": "bs4",
        "charset-normalizer": "charset_normalizer",
        "pyyaml": "yaml",
        "python-dotenv": "dotenv",
        "python-dateutil": "dateutil",
        "python-telegram-bot": "telegram",
    }
    norm = _normalize_pkg_name(package_name)
    candidates = [alias.get(norm, norm.replace("-", "_")), package_name.replace("-", "_"), package_name.lower()]
    files = []
    seen = set()
    for mod_name in candidates:
        try:
            spec = importlib.util.find_spec(mod_name)
        except Exception:
            spec = None
        if spec is None:
            continue
        if spec.submodule_search_locations:
            for loc in spec.submodule_search_locations:
                if os.path.isdir(loc):
                    for dp, _, fns in os.walk(loc):
                        if "__pycache__" in dp:
                            continue
                        for fn in sorted(fns):
                            if fn.endswith(".pyc") or fn.endswith(".pyo"):
                                continue
                            full = os.path.join(dp, fn)
                            if full not in seen:
                                seen.add(full)
                                files.append(full)
        elif spec.origin and os.path.isfile(spec.origin) and not spec.origin.endswith((".pyc", ".pyo")):
            if spec.origin not in seen:
                seen.add(spec.origin)
                files.append(spec.origin)
        if files:
            break
    return json.dumps(files[:400])


def _normalize_pkg_name(name):
    return re.sub(r"[-_.]+", "-", name.strip()).lower()


def _parse_req_name(req_str):
    # Ignore optional extras / environment markers that don't apply
    if ";" in req_str:
        parts = req_str.split(";", 1)
        marker = parts[1].strip().lower()
        if "extra ==" in marker or "extra==" in marker:
            return None
        if "sys_platform" in marker and "linux" not in marker and "android" not in marker:
            return None
        if "os_name" in marker and "posix" not in marker:
            return None
        if "platform_system" in marker and "linux" not in marker:
            return None
        req_str = parts[0]
    m = re.match(r"^\s*([A-Za-z0-9][A-Za-z0-9._-]*)", req_str)
    if not m:
        return None
    return m.group(1)


def get_installed_packages_json():
    pkgs = {}
    search_dirs = []
    if _global_packages_dir and os.path.isdir(_global_packages_dir):
        search_dirs.append((_global_packages_dir, False))
    for d in sys.path:
        if d and d != _global_packages_dir and os.path.isdir(d) and ("site-packages" in d or "requirements" in d or "stdlib" not in d):
            if _global_packages_dir and d.startswith(_global_packages_dir):
                continue
            search_dirs.append((d, True))
    seen_norm = set()
    for base_dir, bundled in search_dirs:
        try:
            entries = os.listdir(base_dir)
        except Exception:
            continue
        for entry in entries:
            if entry.endswith(".dist-info"):
                meta_path = os.path.join(base_dir, entry, "METADATA")
                name = entry.split("-")[0]
                version = ""
                summary = ""
                if os.path.isfile(meta_path):
                    try:
                        with open(meta_path, "r", encoding="utf-8", errors="ignore") as f:
                            for line in f:
                                if line.startswith("Name:"):
                                    name = line.split(":", 1)[1].strip()
                                elif line.startswith("Version:"):
                                    version = line.split(":", 1)[1].strip()
                                elif line.startswith("Summary:"):
                                    summary = line.split(":", 1)[1].strip()
                                elif line.strip() == "":
                                    break
                    except Exception:
                        pass
                norm = _normalize_pkg_name(name)
                if norm not in seen_norm:
                    seen_norm.add(norm)
                    pkgs[norm] = {
                        "name": name,
                        "version": version or "0.0.0",
                        "summary": summary,
                        "bundled": bundled,
                    }
    # Always report pre-bundled packages cleanly if importable
    for known in ["requests", "telebot", "flask", "bs4", "colorama", "urllib3", "certifi", "charset_normalizer", "idna", "werkzeug", "jinja2", "click", "itsdangerous", "markupsafe", "blinker", "soupsieve"]:
        display = {
            "telebot": "pyTelegramBotAPI",
            "bs4": "beautifulsoup4",
            "charset_normalizer": "charset-normalizer",
        }.get(known, known)
        norm = _normalize_pkg_name(display)
        if norm in seen_norm:
            continue
        try:
            mod = importlib.import_module(known)
            ver = getattr(mod, "__version__", "bundled")
            pkgs[norm] = {
                "name": display,
                "version": str(ver),
                "summary": "Ichki paket (offline ishlaydi)",
                "bundled": True,
            }
            seen_norm.add(norm)
        except Exception:
            pass
    return json.dumps(sorted(pkgs.values(), key=lambda x: x["name"].lower()))


def pip_install(job_id, package_spec, stdout_cb, stderr_cb):
    _install_streams()
    _register_job(job_id, stdout_cb, stderr_cb, None)
    try:
        if not _global_packages_dir:
            _call_text_cb(stderr_cb, "Xatolik: paketlar papkasi sozlanmagan.\n")
            return 1
        os.makedirs(_global_packages_dir, exist_ok=True)
        if _global_packages_dir not in sys.path:
            sys.path.insert(0, _global_packages_dir)

        installed_now = set()
        # Parse optional version pin like pkg==1.2.3
        def _split_spec(spec):
            if "==" in spec:
                n, v = spec.split("==", 1)
                return n.strip(), v.strip()
            cleaned = re.split(r"[<>=!~]", spec, 1)[0].strip()
            return cleaned, None

        def _is_already_installed(name):
            norm = _normalize_pkg_name(name)
            try:
                existing = json.loads(get_installed_packages_json())
                for item in existing:
                    if _normalize_pkg_name(item["name"]) == norm:
                        return item["version"]
            except Exception:
                pass
            return None

        def _install_recursive(spec, depth=0):
            if depth > 6:
                return
            name, pinned_ver = _split_spec(spec)
            if not name:
                return
            norm = _normalize_pkg_name(name)
            if norm in installed_now:
                return
            existing_ver = _is_already_installed(name)
            if existing_ver and pinned_ver is None:
                _call_text_cb(stdout_cb, f"Requirement already satisfied: {name} ({existing_ver})\n")
                installed_now.add(norm)
                return

            installed_now.add(norm)
            url = (
                f"https://pypi.org/pypi/{name}/{pinned_ver}/json"
                if pinned_ver
                else f"https://pypi.org/pypi/{name}/json"
            )
            _call_text_cb(stdout_cb, f"Collecting {spec}...\n")
            req = urllib.request.Request(url, headers={"User-Agent": "PyTerm-Android/1.0"})
            ssl_ctx = _get_ssl_context()
            try:
                with urllib.request.urlopen(req, timeout=20, context=ssl_ctx) as resp:
                    meta = json.loads(resp.read().decode("utf-8"))
            except urllib.error.HTTPError as e:
                if e.code == 404:
                    _call_text_cb(stderr_cb, f"ERROR: Could not find a version that satisfies '{spec}' on PyPI\n")
                else:
                    _call_text_cb(stderr_cb, f"ERROR: HTTP {e.code} while fetching '{spec}'\n")
                raise
            except Exception as e:
                _call_text_cb(stderr_cb, f"ERROR: Network error while fetching '{spec}': {e}\n")
                raise

            info = meta.get("info", {})
            real_name = info.get("name", name)
            version = info.get("version", "")
            urls = meta.get("urls", [])

            # Pick pure-python wheel only (compliant with no runtime native .so download)
            wheel = None
            for u in urls:
                fn = u.get("filename", "")
                if u.get("packagetype") == "bdist_wheel" and (
                    fn.endswith("-py3-none-any.whl") or fn.endswith("-py2.py3-none-any.whl")
                ):
                    wheel = u
                    break
            if wheel is None:
                for u in urls:
                    fn = u.get("filename", "")
                    if u.get("packagetype") == "bdist_wheel" and "none-any.whl" in fn:
                        wheel = u
                        break

            if wheel is None:
                _call_text_cb(
                    stderr_cb,
                    f"WARNING: '{real_name}' faqat C/native kengaytmaga ega (pure-Python wheel topilmadi). "
                    "O‘tkazib yuborildi.\n",
                )
                return

            whl_url = wheel["url"]
            whl_name = wheel["filename"]
            size_kb = max(1, int(wheel.get("size", 0)) // 1024)
            _call_text_cb(stdout_cb, f"Downloading {whl_name} ({size_kb} kB)\n")
            dl_req = urllib.request.Request(whl_url, headers={"User-Agent": "PyTerm-Android/1.0"})
            with urllib.request.urlopen(dl_req, timeout=45, context=ssl_ctx) as resp:
                data = resp.read()

            _call_text_cb(stdout_cb, f"Installing {real_name}-{version}...\n")
            with zipfile.ZipFile(BytesIO(data)) as zf:
                for member in zf.namelist():
                    # Prevent zip slip
                    dest = os.path.realpath(os.path.join(_global_packages_dir, member))
                    root = os.path.realpath(_global_packages_dir)
                    if not dest.startswith(root):
                        continue
                    zf.extract(member, _global_packages_dir)

            importlib.invalidate_caches()

            # Recursively install pure-python dependencies
            reqs = info.get("requires_dist") or []
            for r in reqs:
                dep_name = _parse_req_name(r)
                if dep_name:
                    try:
                        _install_recursive(dep_name, depth + 1)
                    except KeyboardInterrupt:
                        raise
                    except Exception:
                        pass

        _install_recursive(package_spec)
        _call_text_cb(stdout_cb, f"\nSuccessfully installed {package_spec}\n")
        return 0
    except KeyboardInterrupt:
        _call_text_cb(stderr_cb, "\n^C\n[O‘rnatish bekor qilindi]\n")
        return 130
    except Exception:
        return 1
    finally:
        _unregister_job(job_id)


def pip_uninstall(package_name, stdout_cb, stderr_cb):
    if not _global_packages_dir or not os.path.isdir(_global_packages_dir):
        _call_text_cb(stderr_cb, "O‘rnatilgan tashqi paketlar topilmadi.\n")
        return 1
    target_norm = _normalize_pkg_name(package_name)
    removed = False
    for entry in list(os.listdir(_global_packages_dir)):
        if entry.endswith(".dist-info"):
            base_name = entry.split("-")[0]
            if _normalize_pkg_name(base_name) == target_norm:
                dist_path = os.path.join(_global_packages_dir, entry)
                record_path = os.path.join(dist_path, "RECORD")
                if os.path.isfile(record_path):
                    try:
                        with open(record_path, "r", encoding="utf-8", errors="ignore") as f:
                            for line in f:
                                rel = line.split(",")[0].strip()
                                if rel:
                                    full = os.path.join(_global_packages_dir, rel)
                                    if os.path.isfile(full):
                                        os.remove(full)
                    except Exception:
                        pass
                shutil.rmtree(dist_path, ignore_errors=True)
                removed = True
    # Clean empty dirs inside packages dir
    for dirpath, dirnames, filenames in os.walk(_global_packages_dir, topdown=False):
        if dirpath != _global_packages_dir and not dirnames and not filenames:
            try:
                os.rmdir(dirpath)
            except Exception:
                pass
    importlib.invalidate_caches()
    if removed:
        _call_text_cb(stdout_cb, f"Successfully uninstalled {package_name}\n")
        return 0
    _call_text_cb(stderr_cb, f"WARNING: Skipping {package_name} as it is not installed in user site-packages.\n")
    return 1


def pip_show(package_name):
    pkgs = json.loads(get_installed_packages_json())
    target_norm = _normalize_pkg_name(package_name)
    for p in pkgs:
        if _normalize_pkg_name(p["name"]) == target_norm:
            loc = "built-in (bundled)" if p.get("bundled") else _global_packages_dir
            return (
                f"Name: {p['name']}\n"
                f"Version: {p['version']}\n"
                f"Summary: {p.get('summary', '')}\n"
                f"Location: {loc}\n"
            )
    return None
