(() => {
    const clamp = (value, min, max) => Math.max(min, Math.min(max, value));
    let active = null;
    let panel = null;
    let hsv = { h: 0, s: 0, v: 0 };
    let dragging = false;
    let positionFrame = null;

    function hexToHsv(hex) {
        const value = /^#[0-9a-f]{6}$/i.test(hex || "") ? hex.substring(1) : "000000";
        const [r, g, b] = [0, 2, 4].map(offset => parseInt(value.substring(offset, offset + 2), 16) / 255);
        const max = Math.max(r, g, b);
        const min = Math.min(r, g, b);
        const delta = max - min;
        let h = 0;
        if (delta) {
            if (max === r) h = 60 * (((g - b) / delta) % 6);
            else if (max === g) h = 60 * ((b - r) / delta + 2);
            else h = 60 * ((r - g) / delta + 4);
        }
        return { h: (h + 360) % 360, s: max ? delta / max : 0, v: max };
    }

    function hsvToHex(color) {
        const h = ((color.h % 360) + 360) % 360;
        const chroma = color.v * color.s;
        const x = chroma * (1 - Math.abs((h / 60) % 2 - 1));
        const m = color.v - chroma;
        const values = h < 60 ? [chroma, x, 0] : h < 120 ? [x, chroma, 0]
            : h < 180 ? [0, chroma, x] : h < 240 ? [0, x, chroma]
            : h < 300 ? [x, 0, chroma] : [chroma, 0, x];
        return "#" + values.map(channel => Math.round((channel + m) * 255).toString(16).padStart(2, "0"))
            .join("").toUpperCase();
    }

    function colorKey(input) {
        if (input.dataset.appearanceField) return `appearance:${input.dataset.appearanceField}`;
        if (input.dataset.framingField) return `framing:${input.dataset.framingScope}:${input.dataset.framingField}`;
        return `field:${input.name || input.id || input.dataset.colorIndex || "color"}`;
    }

    function syncTrigger(trigger, hex) {
        if (!trigger) return;
        trigger.style.setProperty("--picker-color", hex);
        trigger.querySelector(".color-picker-trigger-value").textContent = hex.toUpperCase();
        trigger.setAttribute("aria-label", `${trigger.dataset.colorLabel}: ${hex.toUpperCase()}`);
    }

    function createPanel() {
        if (panel) return panel;
        panel = document.createElement("div");
        panel.className = "color-picker-panel";
        panel.hidden = true;
        panel.setAttribute("role", "dialog");
        panel.setAttribute("aria-modal", "false");
        panel.setAttribute("aria-label", "Choose a color");
        panel.innerHTML = `
            <div class="color-picker-head"><strong>Choose a color</strong><button type="button" data-picker-close aria-label="Close color picker">×</button></div>
            <div class="color-picker-surface" tabindex="0" role="slider" aria-label="Saturation and brightness"
                 aria-valuemin="0" aria-valuemax="100" aria-valuenow="100"><span class="color-picker-cursor"></span></div>
            <label class="color-picker-hue-label">Hue<input class="color-picker-hue" type="range" min="0" max="360" step="1" value="0"/></label>
            <div class="color-picker-value-row"><span class="color-picker-preview" aria-hidden="true"></span>
                <label>Hex<input class="color-picker-hex" type="text" inputmode="text" maxlength="7" spellcheck="false" aria-label="Hex color"/></label></div>
            <div class="color-picker-presets" aria-label="Color presets">
                ${["#FFFFFF", "#000000", "#6DB33F", "#D9ED91", "#F05A36", "#3B82F6", "#A855F7", "#FBBF24"].map(color =>
                    `<button type="button" data-picker-preset="${color}" style="--preset:${color}" aria-label="Use ${color}"></button>`).join("")}
            </div>
            <button type="button" class="color-picker-apply">Apply color</button>`;
        document.body.appendChild(panel);

        const surface = panel.querySelector(".color-picker-surface");
        const updateSurface = event => {
            const rect = surface.getBoundingClientRect();
            hsv.s = clamp((event.clientX - rect.left) / rect.width, 0, 1);
            hsv.v = 1 - clamp((event.clientY - rect.top) / rect.height, 0, 1);
            renderPanel();
        };
        surface.addEventListener("pointerdown", event => {
            dragging = true;
            surface.setPointerCapture(event.pointerId);
            updateSurface(event);
        });
        surface.addEventListener("pointermove", event => { if (dragging) updateSurface(event); });
        surface.addEventListener("pointerup", () => { dragging = false; });
        surface.addEventListener("pointercancel", () => { dragging = false; });
        surface.addEventListener("keydown", event => {
            if (!["ArrowLeft", "ArrowRight", "ArrowUp", "ArrowDown"].includes(event.key)) return;
            event.preventDefault();
            const amount = event.shiftKey ? .1 : .03;
            if (event.key === "ArrowLeft") hsv.s = clamp(hsv.s - amount, 0, 1);
            if (event.key === "ArrowRight") hsv.s = clamp(hsv.s + amount, 0, 1);
            if (event.key === "ArrowUp") hsv.v = clamp(hsv.v + amount, 0, 1);
            if (event.key === "ArrowDown") hsv.v = clamp(hsv.v - amount, 0, 1);
            renderPanel();
        });
        panel.querySelector(".color-picker-hue").addEventListener("input", event => {
            hsv.h = Number(event.target.value) % 360;
            renderPanel();
        });
        panel.querySelectorAll("[data-picker-preset]").forEach(button => button.addEventListener("click", () => {
            hsv = hexToHsv(button.dataset.pickerPreset);
            renderPanel();
        }));
        const hexInput = panel.querySelector(".color-picker-hex");
        const acceptHex = () => {
            if (!/^#[0-9a-f]{6}$/i.test(hexInput.value)) {
                hexInput.setAttribute("aria-invalid", "true");
                return;
            }
            hexInput.removeAttribute("aria-invalid");
            hsv = hexToHsv(hexInput.value);
            renderPanel();
        };
        hexInput.addEventListener("change", acceptHex);
        hexInput.addEventListener("keydown", event => {
            if (event.key === "Enter") {
                event.preventDefault();
                acceptHex();
            }
        });
        hexInput.addEventListener("input", () => hexInput.removeAttribute("aria-invalid"));
        panel.querySelector("[data-picker-close]").addEventListener("click", () => close());
        panel.querySelector(".color-picker-apply").addEventListener("click", apply);
        return panel;
    }

    function renderPanel() {
        if (!panel) return;
        const hex = hsvToHex(hsv);
        const surface = panel.querySelector(".color-picker-surface");
        surface.style.backgroundColor = hsvToHex({ h: hsv.h, s: 1, v: 1 });
        surface.setAttribute("aria-valuenow", String(Math.round(hsv.v * 100)));
        surface.setAttribute("aria-valuetext", `${hex}, saturation ${Math.round(hsv.s * 100)}%, brightness ${Math.round(hsv.v * 100)}%`);
        const cursor = panel.querySelector(".color-picker-cursor");
        cursor.style.left = `${hsv.s * 100}%`;
        cursor.style.top = `${(1 - hsv.v) * 100}%`;
        cursor.style.backgroundColor = hex;
        panel.querySelector(".color-picker-hue").value = String(Math.round(hsv.h));
        panel.querySelector(".color-picker-preview").style.backgroundColor = hex;
        const hexInput = panel.querySelector(".color-picker-hex");
        if (document.activeElement !== hexInput) hexInput.value = hex;
        syncTrigger(active?.trigger, hex);
    }

    function position() {
        positionFrame = null;
        if (!active || !panel || panel.hidden) return;
        if (!active.input.isConnected || !active.trigger.isConnected) {
            close(false);
            return;
        }
        const margin = 12;
        const anchor = active.trigger.getBoundingClientRect();
        const width = panel.offsetWidth;
        const height = panel.offsetHeight;
        const maxLeft = Math.max(margin, window.innerWidth - width - margin);
        const maxTop = Math.max(margin, window.innerHeight - height - margin);
        let top = anchor.bottom + 8;
        if (top + height > window.innerHeight - margin && anchor.top - height - 8 >= margin) {
            top = anchor.top - height - 8;
        }
        panel.style.left = `${Math.round(clamp(anchor.left, margin, maxLeft))}px`;
        panel.style.top = `${Math.round(clamp(top, margin, maxTop))}px`;
    }

    function schedulePosition() {
        if (positionFrame !== null) return;
        positionFrame = requestAnimationFrame(position);
    }

    function open(input, trigger) {
        if (active?.input === input) {
            close();
            return;
        }
        close(false);
        createPanel();
        active = { input, trigger, key: trigger.dataset.colorKey };
        hsv = hexToHsv(input.value);
        panel.hidden = false;
        trigger.setAttribute("aria-expanded", "true");
        renderPanel();
        position();
        surfaceFocus();
    }

    function surfaceFocus() {
        panel.querySelector(".color-picker-surface").focus({ preventScroll: true });
    }

    function close(restoreFocus = true) {
        if (!active || !panel) return;
        const trigger = active.trigger;
        panel.hidden = true;
        trigger.setAttribute("aria-expanded", "false");
        syncTrigger(trigger, active.input.value);
        active = null;
        if (restoreFocus && trigger.isConnected) trigger.focus({ preventScroll: true });
    }

    function apply() {
        if (!active) return;
        const { input, key } = active;
        const hex = hsvToHex(hsv);
        input.value = hex;
        close(false);
        input.dispatchEvent(new Event("change", { bubbles: true }));
        requestAnimationFrame(() => {
            document.querySelector(`[data-color-key="${key}"]`)?.focus({ preventScroll: true });
        });
    }

    function enhance() {
        if (active && (!active.input.isConnected || !active.trigger.isConnected)) close(false);
        document.querySelectorAll('input[type="color"]:not([data-color-picker-ready])').forEach((input, index) => {
            input.dataset.colorPickerReady = "true";
            input.dataset.colorIndex = String(index);
            const label = input.closest(".editor-field")?.querySelector("label")?.textContent.trim() || "Color";
            const trigger = document.createElement("button");
            trigger.type = "button";
            trigger.className = "color-picker-trigger";
            trigger.dataset.colorKey = colorKey(input);
            trigger.dataset.colorLabel = label;
            trigger.setAttribute("aria-haspopup", "dialog");
            trigger.setAttribute("aria-expanded", "false");
            trigger.innerHTML = '<span class="color-picker-trigger-swatch" aria-hidden="true"></span><span class="color-picker-trigger-value"></span>';
            input.insertAdjacentElement("afterend", trigger);
            input.hidden = true;
            syncTrigger(trigger, input.value);
            trigger.addEventListener("click", () => open(input, trigger));
            input.addEventListener("change", () => syncTrigger(trigger, input.value));
        });
    }

    document.addEventListener("pointerdown", event => {
        if (!active || !panel || panel.contains(event.target) || active.trigger.contains(event.target)) return;
        close();
    });
    document.addEventListener("keydown", event => {
        if (active && event.key === "Escape") {
            event.preventDefault();
            close();
        }
    });
    window.addEventListener("resize", schedulePosition);
    window.visualViewport?.addEventListener("resize", schedulePosition);
    window.visualViewport?.addEventListener("scroll", schedulePosition);
    document.addEventListener("scroll", schedulePosition, true);
    new MutationObserver(enhance).observe(document.body, { childList: true, subtree: true });
    enhance();
})();
