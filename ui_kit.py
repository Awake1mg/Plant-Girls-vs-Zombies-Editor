"""Small, dependency-free widgets and colours shared by the editor UI.

Only Tkinter is used here.  Keeping the palette and custom controls in one
module lets the pages and the live-memory panel share a single, quiet style.
"""

from __future__ import annotations

import tkinter as tk
from tkinter import font as tkfont
from tkinter import ttk


# ---------------------------------------------------------------------------
# Palette
# ---------------------------------------------------------------------------
BG = "#F4F6F3"
CARD = "#FFFFFF"
SURFACE = "#FFFFFF"
SURFACE_SOFT = "#F7F9F6"

INK = "#1B2A23"
MUTED = "#6C7A72"
FAINT = "#93A199"

ACCENT = "#1B7A5C"
ACCENT_HOVER = "#16654C"
ACCENT_DARK = "#124736"
ACCENT_SOFT = "#E8F5EF"
ACCENT_SOFT_HOVER = "#DCEFE6"
ACCENT_BORDER = "#BFE0D0"

BORDER = "#E2E8E2"
BORDER_STRONG = "#CCD8D0"

DANGER = "#B24B40"
DANGER_HOVER = "#A03D33"
DANGER_SOFT = "#FBECE9"
DANGER_SOFT_HOVER = "#F6DDD8"
DANGER_BORDER = "#F0D1CB"

WARN = "#8A5B12"
WARN_SOFT = "#FFF7E8"
WARN_BORDER = "#F1E1BD"

# Sidebar
SIDEBAR = "#123C2F"
SIDEBAR_HOVER = "#174837"
SIDEBAR_ACTIVE = "#215B47"
SIDEBAR_TEXT = "#B9D1C3"
SIDEBAR_TEXT_ACTIVE = "#FFFFFF"
SIDEBAR_MUTED = "#7FA394"

# Compatibility aliases for older code paths / external scripts.
GREEN = ACCENT
GREEN_DARK = ACCENT_DARK
GREEN_SOFT = ACCENT_SOFT
GREEN_SOFT_BORDER = ACCENT_BORDER
GOLD = "#E2B259"
GOLD_SOFT = WARN_SOFT
GOLD_BORDER = WARN_BORDER


# ---------------------------------------------------------------------------
# Typography
# ---------------------------------------------------------------------------
FONT = "Microsoft YaHei UI"
FONT_NAV = (FONT, 10, "bold")
FONT_PAGE = (FONT, 18, "bold")
FONT_SECTION = (FONT, 11, "bold")
FONT_BODY = (FONT, 10)
FONT_BODY_BOLD = (FONT, 10, "bold")
FONT_SMALL = (FONT, 9)
FONT_TINY = (FONT, 8)
FONT_BUTTON = (FONT, 10, "bold")
FONT_BUTTON_SMALL = (FONT, 9, "bold")
FONT_SUMMARY_VALUE = (FONT, 15, "bold")


def _parent_bg(parent: tk.Misc) -> str:
    try:
        return str(parent.cget("bg"))
    except Exception:
        return CARD


def _round_rect(
    canvas: tk.Canvas,
    x1: float,
    y1: float,
    x2: float,
    y2: float,
    radius: float,
    **kwargs,
) -> int:
    """Draw a rounded rectangle as a smoothed polygon and return its id."""
    radius = max(0.0, min(float(radius), (x2 - x1) / 2.0, (y2 - y1) / 2.0))
    r = radius
    points = [
        x1 + r, y1, x2 - r, y1, x2, y1, x2, y1 + r,
        x2, y2 - r, x2, y2, x2 - r, y2, x1 + r, y2,
        x1, y2, x1, y2 - r, x1, y1 + r, x1, y1,
    ]
    return canvas.create_polygon(points, smooth=True, splinesteps=30, **kwargs)


# ---------------------------------------------------------------------------
# ttk styles (entries, spinboxes, comboboxes)
# ---------------------------------------------------------------------------
def configure_ttk(root: tk.Misc) -> ttk.Style:
    style = ttk.Style(root)
    try:
        style.theme_use("clam")
    except tk.TclError:
        pass

    style.configure(
        "Clean.TEntry",
        fieldbackground=SURFACE,
        foreground=INK,
        insertcolor=INK,
        bordercolor=BORDER_STRONG,
        lightcolor=BORDER_STRONG,
        darkcolor=BORDER_STRONG,
        padding=(10, 4),
        font=FONT_BODY,
    )
    style.map(
        "Clean.TEntry",
        bordercolor=[("focus", ACCENT)],
        lightcolor=[("focus", ACCENT)],
        darkcolor=[("focus", ACCENT)],
        fieldbackground=[("disabled", SURFACE_SOFT)],
        foreground=[("disabled", FAINT)],
    )

    style.configure(
        "Clean.TSpinbox",
        fieldbackground=SURFACE,
        foreground=INK,
        insertcolor=INK,
        bordercolor=BORDER_STRONG,
        lightcolor=BORDER_STRONG,
        darkcolor=BORDER_STRONG,
        arrowcolor=MUTED,
        background=SURFACE,
        padding=(8, 4),
        font=FONT_BODY,
    )
    style.map(
        "Clean.TSpinbox",
        bordercolor=[("focus", ACCENT)],
        lightcolor=[("focus", ACCENT)],
        darkcolor=[("focus", ACCENT)],
        fieldbackground=[("disabled", SURFACE_SOFT)],
        foreground=[("disabled", FAINT)],
        arrowcolor=[("disabled", BORDER_STRONG), ("active", ACCENT)],
        background=[("active", ACCENT_SOFT), ("disabled", SURFACE_SOFT)],
    )

    style.configure(
        "Clean.TCombobox",
        fieldbackground=SURFACE,
        foreground=INK,
        borderwidth=1,
        arrowcolor=MUTED,
        background=SURFACE,
        bordercolor=BORDER_STRONG,
        lightcolor=BORDER_STRONG,
        darkcolor=BORDER_STRONG,
        padding=(9, 3),
        font=FONT_SMALL,
    )
    style.map(
        "Clean.TCombobox",
        fieldbackground=[
            ("readonly", SURFACE),
            ("disabled", SURFACE_SOFT),
        ],
        foreground=[("disabled", FAINT), ("readonly", INK)],
        selectbackground=[("readonly", SURFACE)],
        selectforeground=[("readonly", INK)],
        arrowcolor=[("disabled", BORDER_STRONG), ("active", ACCENT)],
        background=[("active", ACCENT_SOFT), ("disabled", SURFACE_SOFT)],
        bordercolor=[("focus", ACCENT), ("active", ACCENT)],
        lightcolor=[("focus", ACCENT), ("active", ACCENT)],
        darkcolor=[("focus", ACCENT), ("active", ACCENT)],
    )

    try:
        root.option_add("*TCombobox*Listbox.font", FONT_SMALL)
        root.option_add("*TCombobox*Listbox.background", SURFACE)
        root.option_add("*TCombobox*Listbox.foreground", INK)
        root.option_add("*TCombobox*Listbox.selectBackground", ACCENT_SOFT)
        root.option_add("*TCombobox*Listbox.selectForeground", INK)
        root.option_add("*TCombobox*Listbox.borderWidth", 1)
        root.option_add("*TCombobox*Listbox.relief", "flat")
    except tk.TclError:
        pass
    return style


# ---------------------------------------------------------------------------
# Custom buttons and controls
# ---------------------------------------------------------------------------
_BUTTON_VARIANTS = {
    # variant: (fill, hover fill, foreground, outline, hover outline)
    "primary": (ACCENT, ACCENT_HOVER, "#FFFFFF", ACCENT, ACCENT_HOVER),
    "secondary": (SURFACE, "#F1F7F3", INK, BORDER_STRONG, ACCENT_BORDER),
    "soft": (ACCENT_SOFT, ACCENT_SOFT_HOVER, ACCENT_DARK, ACCENT_BORDER, ACCENT_BORDER),
    "ghost": (None, "#E9F1EB", MUTED, "", ""),
    "danger": (DANGER_SOFT, DANGER_SOFT_HOVER, DANGER, DANGER_BORDER, DANGER_BORDER),
    "danger-quiet": (None, DANGER_SOFT, DANGER, "", ""),
}


class PillButton(tk.Canvas):
    """A compact flat/rounded button that looks consistent across Windows themes."""

    def __init__(
        self,
        parent: tk.Misc,
        text: str,
        command,
        *,
        variant: str = "primary",
        height: int = 38,
        padx: int = 18,
        font=FONT_BUTTON,
        min_width: int = 0,
    ) -> None:
        self._parent_bg = _parent_bg(parent)
        self._text = text
        self._command = command
        self._variant = variant if variant in _BUTTON_VARIANTS else "primary"
        self._font = font
        self._hovered = False
        measured = tkfont.Font(root=parent, font=font).measure(text)
        width = max(int(min_width), int(measured + 2 * padx))
        super().__init__(
            parent,
            width=width,
            height=height,
            bg=self._parent_bg,
            highlightthickness=0,
            bd=0,
            relief="flat",
            cursor="hand2",
            takefocus=1,
        )
        self._shape = _round_rect(
            self, 1, 1, width - 1, height - 1, (height - 2) / 2,
            fill="", outline="", width=1,
        )
        self._label = self.create_text(
            width / 2, height / 2 - 1, text=text, fill=INK, font=font
        )
        self._paint()
        self.bind("<Enter>", self._on_enter)
        self.bind("<Leave>", self._on_leave)
        self.bind("<ButtonRelease-1>", self._on_click)
        self.bind("<Return>", self._on_click)
        self.bind("<space>", self._on_click)
        self.bind("<FocusIn>", lambda _e: self._paint())
        self.bind("<FocusOut>", lambda _e: self._paint())

    def _paint(self) -> None:
        fill, hover_fill, fg, outline, hover_outline = _BUTTON_VARIANTS[self._variant]
        fill = self._parent_bg if fill is None else fill
        current_fill = hover_fill if self._hovered else fill
        current_outline = hover_outline if self._hovered else outline
        focus = self.focus_get() is self
        if focus and not current_outline:
            current_outline = ACCENT_BORDER
        self.itemconfigure(
            self._shape,
            fill=current_fill,
            outline=current_outline or "",
            width=1 if current_outline else 0,
        )
        self.itemconfigure(self._label, fill=fg)

    def _on_enter(self, _event=None) -> None:
        self._hovered = True
        self._paint()

    def _on_leave(self, _event=None) -> None:
        self._hovered = False
        self._paint()

    def _on_click(self, _event=None) -> None:
        try:
            self.focus_set()
        except tk.TclError:
            pass
        if self._command is not None:
            self._command()

    def invoke(self) -> None:
        self._on_click()


class NavItem(tk.Canvas):
    """Rounded sidebar navigation item with hover/active states."""

    def __init__(self, parent: tk.Misc, text: str, command, *, height: int = 42) -> None:
        super().__init__(
            parent,
            width=188,
            height=height,
            bg=SIDEBAR,
            highlightthickness=0,
            bd=0,
            cursor="hand2",
            takefocus=1,
        )
        self._text = text
        self._command = command
        self._active = False
        self._hovered = False
        self.bind("<Configure>", lambda _e: self._draw())
        self.bind("<Enter>", self._on_enter)
        self.bind("<Leave>", self._on_leave)
        self.bind("<ButtonRelease-1>", self._on_click)
        self.bind("<Return>", self._on_click)
        self.bind("<space>", self._on_click)

    def set_active(self, active: bool) -> None:
        if self._active != bool(active):
            self._active = bool(active)
            self._draw()

    def _draw(self) -> None:
        width = max(self.winfo_width(), int(float(self.cget("width"))))
        height = max(self.winfo_height(), int(float(self.cget("height"))))
        self.delete("all")
        fill = SIDEBAR_ACTIVE if self._active else (SIDEBAR_HOVER if self._hovered else SIDEBAR)
        _round_rect(self, 1, 2, width - 1, height - 2, 10, fill=fill, outline=fill)
        if self._active:
            _round_rect(self, 10, height / 2 - 8, 14, height / 2 + 8, 2, fill="#75DDBA", outline="")
        fg = SIDEBAR_TEXT_ACTIVE if self._active else ("#E3F1E9" if self._hovered else SIDEBAR_TEXT)
        self.create_text(
            25, height / 2 - 1, text=self._text, anchor="w", fill=fg, font=FONT_NAV
        )

    def _on_enter(self, _event=None) -> None:
        self._hovered = True
        self._draw()

    def _on_leave(self, _event=None) -> None:
        self._hovered = False
        self._draw()

    def _on_click(self, _event=None) -> None:
        try:
            self.focus_set()
        except tk.TclError:
            pass
        if self._command is not None:
            self._command()


class CheckOption(tk.Canvas):
    """Canvas checkbox with a crisp check mark; keeps using a regular BooleanVar."""

    def __init__(
        self,
        parent: tk.Misc,
        text: str,
        variable: tk.BooleanVar,
        command=None,
        *,
        font=FONT_BODY,
        height: int = 30,
    ) -> None:
        self._parent_bg = _parent_bg(parent)
        self._text = text
        self._variable = variable
        self._command = command
        self._font = font
        self._hovered = False
        measured = tkfont.Font(root=parent, font=font).measure(text)
        super().__init__(
            parent,
            width=int(measured + 40),
            height=height,
            bg=self._parent_bg,
            highlightthickness=0,
            bd=0,
            cursor="hand2",
            takefocus=1,
        )
        self._trace = variable.trace_add("write", lambda *_: self._draw())
        self.bind("<ButtonRelease-1>", self._on_click)
        self.bind("<Return>", self._on_click)
        self.bind("<space>", self._on_click)
        self.bind("<Enter>", self._on_enter)
        self.bind("<Leave>", self._on_leave)
        self._draw()

    def _draw(self) -> None:
        try:
            checked = bool(self._variable.get())
        except tk.TclError:
            return
        self.delete("all")
        height = max(self.winfo_height(), int(float(self.cget("height"))))
        size = 18
        x = 1
        y = (height - size) / 2
        if checked:
            fill, outline = ACCENT, ACCENT
        else:
            fill = SURFACE
            outline = ACCENT_BORDER if self._hovered else "#C5D2CA"
        _round_rect(self, x, y, x + size, y + size, 5, fill=fill, outline=outline, width=1)
        if checked:
            self.create_line(
                x + 4, y + 9, x + 7.5, y + 12.5, x + 14, y + 5,
                fill="#FFFFFF", width=2, capstyle="round", joinstyle="round",
            )
        self.create_text(
            x + size + 10, height / 2 - 1, text=self._text, anchor="w",
            fill=INK, font=self._font,
        )

    def _on_enter(self, _event=None) -> None:
        self._hovered = True
        self._draw()

    def _on_leave(self, _event=None) -> None:
        self._hovered = False
        self._draw()

    def _on_click(self, _event=None) -> None:
        try:
            self.focus_set()
        except tk.TclError:
            pass
        self._variable.set(not bool(self._variable.get()))
        if self._command is not None:
            self._command()


class ToggleCard(tk.Frame):
    """A titled setting with a small animated-style switch on the right."""

    def __init__(
        self,
        parent: tk.Misc,
        title: str,
        caption: str,
        variable: tk.BooleanVar,
        command=None,
    ) -> None:
        super().__init__(
            parent,
            bg=SURFACE,
            highlightbackground=BORDER,
            highlightthickness=1,
            padx=14,
            pady=5,
        )
        self.variable = variable
        self.command = command
        self._title = tk.Label(
            self, text=title, bg=SURFACE, fg=INK, font=FONT_BODY_BOLD, anchor="w"
        )
        self._caption = tk.Label(
            self, text=caption, bg=SURFACE, fg=MUTED, font=FONT_SMALL, anchor="w"
        )
        self._title.grid(row=0, column=0, sticky="w")
        self._caption.grid(row=1, column=0, sticky="w", pady=(1, 0))
        self.grid_columnconfigure(0, weight=1)
        self._switch = tk.Canvas(
            self, width=42, height=24, bg=SURFACE, highlightthickness=0,
            bd=0, cursor="hand2", takefocus=1,
        )
        self._switch.grid(row=0, column=1, rowspan=2, sticky="e", padx=(12, 0))
        for widget in (self, self._title, self._caption, self._switch):
            widget.bind("<ButtonRelease-1>", self._on_click)
            try:
                widget.configure(cursor="hand2")
            except tk.TclError:
                pass
        self._switch.bind("<Return>", self._on_click)
        self._switch.bind("<space>", self._on_click)
        self._trace = variable.trace_add("write", lambda *_: self._sync())
        self._sync()

    def _sync(self) -> None:
        try:
            on = bool(self.variable.get())
        except tk.TclError:
            return
        canvas = self._switch
        canvas.delete("all")
        track_fill = ACCENT if on else "#C9D6CE"
        _round_rect(canvas, 2, 3, 40, 21, 9, fill=track_fill, outline=track_fill)
        center = 28 if on else 13
        canvas.create_oval(
            center - 8, 4, center + 8, 20,
            fill="#FFFFFF", outline=("#D5E7DE" if on else "#B9C8BE"), width=1,
        )
        self.configure(highlightbackground=ACCENT_BORDER if on else BORDER)

    def _on_click(self, _event=None) -> None:
        try:
            self.variable.set(not bool(self.variable.get()))
        except tk.TclError:
            return
        if self.command is not None:
            self.command()


class ScrollableFrame(tk.Frame):
    """A width-responsive frame with a vertical scrollbar and mouse-wheel support."""

    def __init__(self, parent: tk.Misc, *, background: str = CARD) -> None:
        super().__init__(parent, bg=background)
        self.canvas = tk.Canvas(
            self, bg=background, highlightthickness=0, bd=0,
            yscrollincrement=24,
        )
        self.scrollbar = ttk.Scrollbar(self, orient="vertical", command=self.canvas.yview)
        self.canvas.configure(yscrollcommand=self.scrollbar.set)
        self.canvas.grid(row=0, column=0, sticky="nsew")
        self.scrollbar.grid(row=0, column=1, sticky="ns")
        self.grid_rowconfigure(0, weight=1)
        self.grid_columnconfigure(0, weight=1)

        self.content = tk.Frame(self.canvas, bg=background)
        self._window = self.canvas.create_window(
            (0, 0), window=self.content, anchor="nw"
        )
        self.content.bind("<Configure>", self._update_scroll_region, add="+")
        self.canvas.bind(
            "<Configure>",
            lambda event: self.canvas.itemconfigure(self._window, width=event.width),
            add="+",
        )

    def _update_scroll_region(self, _event=None) -> None:
        try:
            self.canvas.configure(scrollregion=self.canvas.bbox("all"))
        except tk.TclError:
            pass

    def bind_mousewheel(self) -> None:
        """Bind scrolling to the completed page subtree after its widgets exist."""
        def bind_tree(widget: tk.Misc) -> None:
            widget.bind("<MouseWheel>", self._on_mousewheel, add="+")
            widget.bind("<Button-4>", self._on_mousewheel, add="+")
            widget.bind("<Button-5>", self._on_mousewheel, add="+")
            for child in widget.winfo_children():
                bind_tree(child)

        bind_tree(self.content)
        self.canvas.bind("<MouseWheel>", self._on_mousewheel, add="+")
        self.canvas.bind("<Button-4>", self._on_mousewheel, add="+")
        self.canvas.bind("<Button-5>", self._on_mousewheel, add="+")

    def _on_mousewheel(self, event) -> str:
        if getattr(event, "num", None) == 4:
            units = -3
        elif getattr(event, "num", None) == 5:
            units = 3
        else:
            delta = int(getattr(event, "delta", 0))
            units = -int(delta / 120) if abs(delta) >= 120 else (-1 if delta > 0 else 1)
        self.canvas.yview_scroll(units, "units")
        return "break"
