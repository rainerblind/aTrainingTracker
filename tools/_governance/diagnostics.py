"""Stdlib-only facade binding, dual-alias resolution, and structured exception diagnostics for `tools/_governance/`."""

import contextlib
import logging
import os
import sys

class _DynamicStderrHandler(logging.Handler):
    """Emits formatted diagnostic records to the active `sys.stderr` (honoring test stderr redirection)."""

    def emit(self, record):
        try:
            sys.stderr.write(self.format(record) + "\n")
        except Exception:
            self.handleError(record)


_LOGGER = logging.getLogger("att.verify_requirement_governance")
_LOGGER.setLevel(logging.WARNING)
_LOGGER.propagate = False
if not any(isinstance(h, _DynamicStderrHandler) for h in _LOGGER.handlers):
    _handler = _DynamicStderrHandler()
    _handler.setLevel(logging.WARNING)
    _handler.setFormatter(logging.Formatter("[%(levelname)s] %(message)s"))
    _LOGGER.addHandler(_handler)

_FACADE_ALIASES = ("tools.verify_requirement_governance", "verify_requirement_governance")
_ACTIVE_FACADE_STACK = []
_REGISTERED_FACADES = []
_ORIGINALS = {}
_MISSING = object()
_DEFAULT_FACADE_FILE = os.path.abspath(
    os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "verify_requirement_governance.py")
)


class _DictFacade:
    """Thin attribute view over a live `globals()` dict for synthetic exec invocations."""

    def __init__(self, mapping):
        object.__setattr__(self, "_mapping", mapping)

    def __getattr__(self, name):
        mapping = object.__getattribute__(self, "_mapping")
        if name in mapping:
            return mapping[name]
        raise AttributeError(name)


def _is_canonical_namespace(namespace):
    """Returns True when `namespace` belongs to a canonical loaded alias or `__main__` facade."""
    name = namespace.get("__name__")
    if name in _FACADE_ALIASES:
        return True
    if name == "__main__":
        mf = namespace.get("__file__")
        if mf and os.path.abspath(mf) == _DEFAULT_FACADE_FILE:
            return True
    return False


def _register_originals(namespace):
    """Records original bindings for canonical aliases and registers synthetic exec fallbacks."""
    if _is_canonical_namespace(namespace):
        for key, val in namespace.items():
            _ORIGINALS.setdefault(key, set()).add(id(val))
        return
    ns_id = id(namespace)
    for existing in _REGISTERED_FACADES:
        if id(object.__getattribute__(existing, "_mapping")) == ns_id:
            return
    _REGISTERED_FACADES.append(_DictFacade(namespace))


def unregister_facade(namespace):
    """Removes a synthetic facade namespace from `_REGISTERED_FACADES` to prevent test retention/leaks."""
    if namespace is None:
        return
    if isinstance(namespace, _DictFacade):
        ns = object.__getattribute__(namespace, "_mapping")
    elif isinstance(namespace, dict):
        ns = namespace
    else:
        ns = getattr(namespace, "__dict__", None)
    if ns is None:
        return
    ns_id = id(ns)
    _REGISTERED_FACADES[:] = [
        reg for reg in _REGISTERED_FACADES
        if id(object.__getattribute__(reg, "_mapping")) != ns_id
    ]


@contextlib.contextmanager
def active_facade(facade):
    """Temporarily binds an explicit facade object/dict for synthetic CLI/module invocations."""
    if facade is None:
        yield None
        return
    wrapped = _DictFacade(facade) if isinstance(facade, dict) else facade
    _ACTIVE_FACADE_STACK.append(wrapped)
    try:
        yield wrapped
    finally:
        _ACTIVE_FACADE_STACK.pop()


@contextlib.contextmanager
def sync_twin_overrides(namespace):
    """Temporarily mirrors active monkeypatch overrides from twin facade aliases into `namespace`."""
    saved = {}
    for mod in _iter_facade_modules():
        mod_dict = object.__getattribute__(mod, "_mapping") if isinstance(mod, _DictFacade) else mod.__dict__
        if mod_dict is namespace:
            continue
        for key, orig_ids in _ORIGINALS.items():
            val = mod_dict.get(key, _MISSING)
            cur = namespace.get(key, _MISSING)
            if val is not _MISSING and id(val) not in orig_ids and (cur is _MISSING or id(cur) in orig_ids):
                saved[key] = cur
                namespace[key] = val
    try:
        yield
    finally:
        for key, prev in saved.items():
            if prev is _MISSING:
                namespace.pop(key, None)
            else:
                namespace[key] = prev


def _iter_facade_modules():
    """Yields loaded canonical facade aliases; falls back to `_REGISTERED_FACADES` only when none are loaded."""
    seen = set()
    yielded_canonical = False
    for alias in _FACADE_ALIASES:
        mod = sys.modules.get(alias)
        if mod is not None and id(mod.__dict__) not in seen:
            seen.add(id(mod.__dict__))
            yielded_canonical = True
            yield mod
    main_mod = sys.modules.get("__main__")
    if main_mod is not None and id(main_mod.__dict__) not in seen:
        mf = getattr(main_mod, "__file__", None)
        if mf and os.path.abspath(mf) == _DEFAULT_FACADE_FILE:
            seen.add(id(main_mod.__dict__))
            yielded_canonical = True
            yield main_mod
    if yielded_canonical:
        return
    for reg in reversed(_REGISTERED_FACADES):
        ns = object.__getattribute__(reg, "_mapping")
        if id(ns) not in seen:
            seen.add(id(ns))
            yield reg


def _facade(explicit=None):
    """Resolves the active `verify_requirement_governance` facade across dual aliases and `__main__`."""
    if explicit is not None:
        return explicit
    if _ACTIVE_FACADE_STACK:
        return _ACTIVE_FACADE_STACK[-1]
    for mod in _iter_facade_modules():
        return mod
    return None


def _facade_attr(name, default=_MISSING):
    """Resolves `name` preferring any monkeypatched override on either facade alias."""
    if _ACTIVE_FACADE_STACK:
        val = getattr(_ACTIVE_FACADE_STACK[-1], name, _MISSING)
        if val is not _MISSING:
            return val
    orig_ids = _ORIGINALS.get(name)
    first_found = _MISSING
    for mod in _iter_facade_modules():
        val = getattr(mod, name, _MISSING)
        if val is _MISSING:
            continue
        if first_found is _MISSING:
            first_found = val
        if orig_ids is not None and id(val) not in orig_ids:
            return val
    if first_found is not _MISSING:
        return first_found
    if default is not _MISSING:
        return default
    raise AttributeError(f"verify_requirement_governance facade has no attribute {name!r}")


def _facade_file():
    """Returns the active facade's `__file__` path, honoring `patch.object(vrg, '__file__', ...)`."""
    if _ACTIVE_FACADE_STACK:
        f = getattr(_ACTIVE_FACADE_STACK[-1], "__file__", None)
        if f:
            return f
    first_file = None
    for mod in _iter_facade_modules():
        f = getattr(mod, "__file__", None)
        if not f:
            continue
        if first_file is None:
            first_file = f
        if os.path.abspath(f) != _DEFAULT_FACADE_FILE:
            return f
    return first_file or _DEFAULT_FACADE_FILE


def _log_swallowed_exception(context, exc):
    """Emits a visible WARNING diagnostic to stderr without polluting CLI stdout/JSON."""
    _LOGGER.warning("verify_requirement_governance[%s] caught %s: %s", context, type(exc).__name__, exc)


class _FacadeProxy:
    """Attribute proxy that dynamically resolves symbols against the active facade."""

    def __getattr__(self, name):
        return _facade_attr(name)


gov = _FacadeProxy()
