(() => {
    const config = window.KIRINUKI_EDITOR;
    if (!config) return;

    const $ = id => document.getElementById(id);
    const clone = value => JSON.parse(JSON.stringify(value));
    const esc = value => String(value ?? "").replace(/[&<>"']/g,
        c => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
    const base = `/videos/${config.videoId}/clips/${config.clipIndex}/editor`;
    const state = {
        project: null,
        doc: null,
        revision: 0,
        selectedShotId: null,
        timelineTime: 0,
        zoom: 1,
        dirty: false,
        conflict: false,
        sequence: 0,
        undo: [],
        redo: [],
        saveTimer: null,
        savingPromise: null,
        renderTimer: null,
        draggingId: null,
        seeking: false,
        activeTab: "design",
        toastTimer: null
    };

    const player = $("sourcePlayer");
    const backdropPlayer = $("backdropPlayer");
    const brollPlayer = $("brollVideoPreview");
    const BLOCKS = ["SOURCE", "SLAM", "HIGHLIGHT", "TERMINAL", "CODE", "LOGO_WALL", "DIAGRAM", "STAMP",
        "COUNTER", "IMAGE", "OUTRO"];
    const TYPES = ["SPEAKER", "CODE", "DIALOGUE_2UP", "DIALOGUE_3UP", "MIXED", "KINETIC"];
    const FRAMING_MODES = ["auto", "smart-crop", "blur-fill", "brand", "split", "fit", "manual"];
    const DEFAULT_APPEARANCE = {
        fontFamily: null, fontAsset: null, fontWeight: 700, textColor: "#FFFFFF", highlightColor: "#FFFF00",
        outlineColor: "#000000", outlineWidth: 4, shadowDepth: 2, backgroundColor: "#000000", backgroundOpacity: 0
    };
    const DEFAULT_FRAMING = {
        mode: "auto", background: "solid", backgroundColor: "#101210", backgroundEndColor: "#253321",
        backgroundAsset: null, foregroundScale: 1, verticalPosition: .5, blurStrength: 18
    };
    const CAPTION_PRESETS = {
        spring: { template: "pop", uppercase: false, appearance: { ...DEFAULT_APPEARANCE, highlightColor: "#6DB33F" } },
        minimal: { template: "static", uppercase: false, appearance: { ...DEFAULT_APPEARANCE, fontWeight: 500, outlineWidth: 0, shadowDepth: 1 } },
        bold: { template: "karaoke", uppercase: true, appearance: { ...DEFAULT_APPEARANCE, fontWeight: 800, highlightColor: "#6DB33F", outlineWidth: 5 } },
        clean: { template: "static", uppercase: false, appearance: { ...DEFAULT_APPEARANCE, fontWeight: 600, outlineWidth: 2, shadowDepth: 0, backgroundOpacity: .65 } }
    };

    async function api(path, options = {}) {
        const response = await fetch(path, {
            ...options,
            headers: options.body instanceof FormData ? options.headers : { "Content-Type": "application/json", ...(options.headers || {}) }
        });
        if (response.status === 409) {
            state.conflict = true;
            setSaveStatus("Version conflict", "error");
            showAlert("This project changed in another window. Reload the page before making more edits.");
            throw new Error("Project version conflict");
        }
        if (!response.ok) {
            let message = `Request failed (${response.status})`;
            try {
                const problem = await response.json();
                message = problem.detail || problem.title || message;
            } catch (ignored) {
            }
            throw new Error(message);
        }
        return response.status === 204 ? null : response.json();
    }

    function showAlert(message) {
        $("editorAlertText").textContent = message;
        $("editorAlert").hidden = false;
    }

    function clearAlert() {
        $("editorAlert").hidden = true;
    }

    function toast(message) {
        clearTimeout(state.toastTimer);
        $("editorToast").textContent = message;
        $("editorToast").hidden = false;
        state.toastTimer = setTimeout(() => { $("editorToast").hidden = true; }, 2600);
    }

    function formatTime(seconds, tenths = true) {
        const safe = Math.max(0, Number(seconds) || 0);
        const minutes = Math.floor(safe / 60);
        const secs = Math.floor(safe % 60);
        const decimal = Math.floor((safe % 1) * 10);
        return `${minutes}:${String(secs).padStart(2, "0")}${tenths ? "." + decimal : ""}`;
    }

    function selectedShot() {
        return state.doc?.shots.find(shot => shot.id === state.selectedShotId) || null;
    }

    function selectedIndex() {
        return state.doc?.shots.findIndex(shot => shot.id === state.selectedShotId) ?? -1;
    }

    function assetFor(reference) {
        if (!reference?.startsWith("asset:")) return null;
        const name = reference.substring(6);
        return state.project.assets.find(asset => asset.name === name) || null;
    }

    function normalizeDocument(document) {
        document.framing = { ...DEFAULT_FRAMING, ...(document.framing || {}) };
        document.captionStyle.appearance = { ...DEFAULT_APPEARANCE, ...(document.captionStyle.appearance || {}) };
        document.shots.forEach(shot => { if (shot.framing === undefined) shot.framing = null; });
        return document;
    }

    async function registerFonts(assets) {
        state.fontFamilies = state.fontFamilies || new Set();
        for (const asset of (assets || []).filter(item => item.kind === "font" && item.fontFamily)) {
            if (state.fontFamilies.has(asset.name)) continue;
            try {
                const face = new FontFace(asset.fontFamily, `url("${asset.url}")`);
                const loaded = await face.load();
                document.fonts.add(loaded);
                state.fontFamilies.add(asset.name);
            } catch (error) {
                console.warn("Could not load caption font", error);
            }
            updateCaptionPreview();
        }
    }

    function rgba(hex, opacity) {
        const value = /^#[0-9a-f]{6}$/i.test(hex || "") ? hex.substring(1) : "000000";
        const channels = [0, 2, 4].map(offset => parseInt(value.substring(offset, offset + 2), 16));
        return `rgba(${channels.join(",")},${Number(opacity) || 0})`;
    }

    function setSaveStatus(text, kind = "") {
        $("saveStatus").className = "save-status " + kind;
        $("saveStatus").innerHTML = `<span class="save-dot"></span>${esc(text)}`;
    }

    function markDirty() {
        state.sequence++;
        state.dirty = true;
        setSaveStatus("Unsaved changes", "dirty");
        scheduleSave();
    }

    function scheduleSave(delay = 700) {
        clearTimeout(state.saveTimer);
        if (state.conflict) return;
        state.saveTimer = setTimeout(() => saveNow(), delay);
    }

    async function saveNow() {
        clearTimeout(state.saveTimer);
        if (state.conflict || !state.dirty) return !state.conflict;
        if (state.savingPromise) return state.savingPromise;
        const sequence = state.sequence;
        const document = clone(state.doc);
        setSaveStatus("Saving…", "dirty");
        state.savingPromise = (async () => {
            try {
                const response = await api(`${base}/project`, {
                    method: "PUT",
                    body: JSON.stringify({ revision: state.revision, document })
                });
                state.revision = response.revision;
                updateProjectMetadata(response);
                state.dirty = state.sequence !== sequence;
                setSaveStatus(state.dirty ? "Unsaved changes" : "All changes saved", state.dirty ? "dirty" : "");
                return true;
            } catch (error) {
                setSaveStatus("Save failed", "error");
                showAlert(error.message);
                return false;
            } finally {
                state.savingPromise = null;
            }
        })();
        const saved = await state.savingPromise;
        if (state.dirty && !state.conflict) scheduleSave(100);
        return saved;
    }

    async function flushSaves() {
        for (let attempt = 0; attempt < 5 && state.dirty && !state.conflict; attempt++) {
            if (!await saveNow()) return false;
        }
        return !state.dirty && !state.conflict;
    }

    function updateProjectMetadata(response) {
        state.project = { ...state.project, ...response, document: undefined };
        state.project.assets = response.assets || state.project.assets || [];
        renderHeader();
        renderAssets();
        registerFonts(state.project.assets);
    }

    async function loadProject() {
        try {
            const response = await api(`${base}/project`);
            state.project = response;
            state.doc = normalizeDocument(response.document);
            state.revision = response.revision;
            state.selectedShotId = state.doc.shots[0]?.id || null;
            state.timelineTime = 0;
            player.src = response.sourceUrl;
            backdropPlayer.src = response.sourceUrl;
            player.volume = Math.min(1, state.doc.audio.sourceVolume);
            setSaveStatus("All changes saved");
            renderAll();
            registerFonts(response.assets);
            if (["QUEUED", "RENDERING"].includes(response.status)) scheduleRenderRefresh();
        } catch (error) {
            showAlert(error.message);
            setSaveStatus("Could not load", "error");
        }
    }

    function snapshot() {
        return { doc: clone(state.doc), selectedShotId: state.selectedShotId, timelineTime: state.timelineTime };
    }

    function restoreSnapshot(value) {
        state.doc = clone(value.doc);
        state.selectedShotId = value.selectedShotId;
        state.timelineTime = value.timelineTime;
        renderAll();
        seekTimeline(state.timelineTime);
        markDirty();
    }

    function pushUndo(value = snapshot()) {
        state.undo.push(value);
        if (state.undo.length > 100) state.undo.shift();
        state.redo = [];
    }

    function mutate(callback, normalize = false) {
        if (!state.doc || state.conflict) return;
        pushUndo();
        callback();
        if (normalize) normalizeTimeline();
        state.doc.duration = state.doc.shots.reduce((sum, shot) => sum + (shot.out - shot.in), 0);
        renderAll();
        markDirty();
    }

    function undo() {
        if (!state.undo.length) return;
        state.redo.push(snapshot());
        restoreSnapshot(state.undo.pop());
    }

    function redo() {
        if (!state.redo.length) return;
        state.undo.push(snapshot());
        restoreSnapshot(state.redo.pop());
    }

    function normalizeTimeline() {
        let cursor = 0;
        state.doc.shots.forEach(shot => {
            const duration = Math.max(0.1, shot.out - shot.in);
            shot.in = cursor;
            shot.out = cursor + duration;
            cursor = shot.out;
        });
    }

    function newShot(block, duration = 3) {
        const current = selectedShot();
        const sourceIn = block === "OUTRO" ? 0
            : Math.min(current?.sourceIn ?? 0, Math.max(0, state.doc.sourceDuration - duration));
        const id = crypto.randomUUID();
        return {
            id, in: 0, out: duration, sourceIn, block,
            headline: block === "HIGHLIGHT" ? "Your headline" : block === "OUTRO" ? "Follow for more" : null,
            subline: block === "HIGHLIGHT" ? "Add supporting context" : null,
            lines: null, logos: null, imageQuery: null, zoom: 1, transition: null,
            type: "SPEAKER", speaker: null, speakers: null, kinetic: null, focus: null,
            captions: null, captionStyle: null, framing: null
        };
    }

    function addShot(block) {
        if (block === "OUTRO") {
            const existing = state.doc.shots.find(shot => shot.block === "OUTRO");
            if (existing) {
                selectShot(existing.id);
                toast("This project already has an outro");
                return;
            }
        }
        const shot = newShot(block, block === "OUTRO" ? 2.5 : 3);
        if (block === "IMAGE") {
            const asset = state.project.assets.find(item => item.kind === "image" || item.kind === "video");
            if (!asset) {
                switchTab("assets");
                toast("Upload an image or video first");
                return;
            }
            shot.imageQuery = "asset:" + asset.name;
        }
        mutate(() => {
            const index = block === "OUTRO" ? state.doc.shots.length - 1 : selectedIndex();
            state.doc.shots.splice(index < 0 ? state.doc.shots.length : index + 1, 0, shot);
            state.selectedShotId = shot.id;
            state.timelineTime = shot.in;
        }, true);
        seekTimeline(selectedShot().in);
    }

    function splitSelected() {
        const shot = selectedShot();
        if (!shot) return;
        const offset = state.timelineTime - shot.in;
        if (offset < 0.1 || shot.out - state.timelineTime < 0.1) {
            toast("Place the playhead at least 0.1 seconds from both edges");
            return;
        }
        mutate(() => {
            const index = selectedIndex();
            const right = clone(shot);
            right.id = crypto.randomUUID();
            shot.out = state.timelineTime;
            right.in = state.timelineTime;
            right.sourceIn = shot.sourceIn + offset;
            state.doc.shots.splice(index + 1, 0, right);
            state.selectedShotId = right.id;
        });
    }

    function duplicateSelected() {
        const shot = selectedShot();
        if (!shot) return;
        mutate(() => {
            const copy = clone(shot);
            copy.id = crypto.randomUUID();
            state.doc.shots.splice(selectedIndex() + 1, 0, copy);
            state.selectedShotId = copy.id;
        }, true);
    }

    function deleteSelected() {
        if (!selectedShot()) return;
        if (state.doc.shots.length === 1) {
            toast("A project needs at least one shot");
            return;
        }
        mutate(() => {
            const index = selectedIndex();
            state.doc.shots.splice(index, 1);
            const next = state.doc.shots[Math.min(index, state.doc.shots.length - 1)];
            state.selectedShotId = next.id;
            state.timelineTime = next.in;
        }, true);
        seekTimeline(state.timelineTime);
    }

    function moveSelected(direction) {
        const index = selectedIndex();
        const target = index + direction;
        if (index < 0 || target < 0 || target >= state.doc.shots.length) return;
        mutate(() => {
            const [shot] = state.doc.shots.splice(index, 1);
            state.doc.shots.splice(target, 0, shot);
            state.timelineTime = target === 0 ? 0 : state.doc.shots[target - 1].out;
        }, true);
    }

    function reorder(draggedId, targetId) {
        if (!draggedId || draggedId === targetId) return;
        const from = state.doc.shots.findIndex(shot => shot.id === draggedId);
        const to = state.doc.shots.findIndex(shot => shot.id === targetId);
        if (from < 0 || to < 0) return;
        mutate(() => {
            const [shot] = state.doc.shots.splice(from, 1);
            state.doc.shots.splice(to, 0, shot);
            state.selectedShotId = shot.id;
            state.timelineTime = shot.in;
        }, true);
    }

    function renderAll() {
        if (!state.doc) return;
        renderHeader();
        renderShotList();
        renderInspector();
        renderCaptions();
        renderAudio();
        renderAssets();
        renderTimeline();
        updatePreviewVisuals();
        updateTimeUI();
        $("undoBtn").disabled = !state.undo.length;
        $("redoBtn").disabled = !state.redo.length;
    }

    function renderHeader() {
        if (!state.project) return;
        const status = state.project.status;
        const rendering = status === "QUEUED" || status === "RENDERING";
        const previousExport = state.project.renderedRevision != null
            && state.project.renderedRevision !== state.project.revision;
        $("renderBtn").disabled = rendering || state.conflict;
        $("renderBtn").textContent = rendering ? "Rendering…"
            : status === "FAILED" ? "Retry render"
            : previousExport || status === "DRAFT" && state.project.revision > 1 ? "Render latest changes" : "Render video";
        $("exportBtn").hidden = !state.project.exportUrl;
        $("exportBtn").textContent = previousExport ? "Download previous export" : "Download export";
        $("exportBtn").title = previousExport ? "This export does not include your latest edits" : "";
        if (state.project.exportUrl) $("exportBtn").href = state.project.exportUrl;
        if (status === "FAILED" && state.project.lastError) showAlert("Render failed: " + state.project.lastError);
    }

    function renderShotList() {
        $("shotCount").textContent = state.doc.shots.length;
        $("shotList").innerHTML = state.doc.shots.map((shot, index) => `
            <button class="editor-shot-item ${shot.id === state.selectedShotId ? "selected" : ""}" draggable="true"
                    data-shot-id="${esc(shot.id)}">
                <span class="shot-number">${index + 1}</span>
                <span class="shot-list-copy"><strong>${esc(shot.headline || shot.block.replaceAll("_", " "))}</strong>
                    <span>${esc(shot.type || "SPEAKER")} · source ${formatTime(shot.sourceIn, false)}</span></span>
                <span class="shot-list-duration">${(shot.out - shot.in).toFixed(1)}s</span>
            </button>`).join("");
    }

    function options(values, current) {
        return values.map(value => `<option value="${value}" ${value === current ? "selected" : ""}>${value.replaceAll("_", " ")}</option>`).join("");
    }

    function renderInspector() {
        const shot = selectedShot();
        if (!shot) {
            $("designTab").innerHTML = '<div class="inspector-empty">Select a shot to adjust its design and timing.</div>';
            return;
        }
        const focus = shot.focus || { x: 0, y: 0, w: 1, h: 1 };
        const outro = shot.block === "OUTRO";
        const designed = shot.block !== "SOURCE";
        const hasSubline = ["HIGHLIGHT", "COUNTER", "OUTRO"].includes(shot.block);
        const hasLines = ["TERMINAL", "CODE", "DIAGRAM"].includes(shot.block);
        const hasSpeakers = ["DIALOGUE_2UP", "DIALOGUE_3UP"].includes(shot.type);
        $("designTab").innerHTML = `
            <div class="inspector-section-head"><div><span class="editor-eyebrow">Selected shot</span><h3>${esc(shot.block.replaceAll("_", " "))}</h3></div></div>
            <div class="inspector-group">
                <div class="inspector-group-title">Content</div>
                <div class="editor-field"><label>Block</label><select data-shot-field="block">${options(BLOCKS, shot.block)}</select></div>
                ${!designed ? `<div class="editor-field"><label>Layout</label><select data-shot-field="type">${options(TYPES, shot.type || "SPEAKER")}</select></div>` : ""}
                ${designed ? `<div class="editor-field"><label>Headline</label><textarea data-shot-field="headline">${esc(shot.headline)}</textarea></div>` : ""}
                ${hasSubline ? `<div class="editor-field"><label>Supporting text</label><textarea data-shot-field="subline">${esc(shot.subline)}</textarea></div>` : ""}
                ${hasLines ? `<div class="editor-field"><label>Lines <span class="editor-range-value">one per line</span></label><textarea data-shot-field="lines">${esc((shot.lines || []).join("\n"))}</textarea></div>` : ""}
                ${hasSpeakers ? `<div class="editor-field"><label>Speakers <span class="editor-range-value">comma separated</span></label><input data-shot-field="speakers" value="${esc((shot.speakers || []).join(", "))}"/></div>` : ""}
                ${outro ? '<p class="editor-help">This card starts after the complete source clip. It stays silent unless you add background music.</p>' : ""}
            </div>
            ${outro ? "" : framingControls("shot")}
            <div class="inspector-group">
                <div class="inspector-group-title">Timing</div>
                ${outro ? `<div class="editor-field"><label>Duration</label><input type="number" min="0.1" max="${state.doc.sourceDuration}" step="0.1" data-shot-field="duration" value="${(shot.out - shot.in).toFixed(2)}"/></div>` : `<div class="editor-field-row">
                    <div class="editor-field"><label>Duration</label><input type="number" min="0.1" max="${state.doc.sourceDuration}" step="0.1" data-shot-field="duration" value="${(shot.out - shot.in).toFixed(2)}"/></div>
                    <div class="editor-field"><label>Source start</label><input type="number" min="0" max="${state.doc.sourceDuration}" step="0.1" data-shot-field="sourceIn" value="${shot.sourceIn.toFixed(2)}"/></div>
                </div>`}
                <div class="editor-field"><label>Zoom <span class="editor-range-value">${Number(shot.zoom || 1).toFixed(2)}×</span></label><input type="range" min="1" max="2" step="0.01" data-shot-field="zoom" value="${shot.zoom || 1}"/></div>
                <p class="editor-help">${outro ? "Adding this outro extends the export; it never replaces source footage." : "Timeline and source positions are independent, so reordering never changes the footage inside a shot."}</p>
            </div>
            ${outro ? "" : `<div class="inspector-group">
                <div class="inspector-group-title">Manual crop</div>
                <div class="editor-field-row">
                    <div class="editor-field"><label>X</label><input type="number" min="0" max="1" step="0.01" data-focus-field="x" value="${focus.x}"/></div>
                    <div class="editor-field"><label>Y</label><input type="number" min="0" max="1" step="0.01" data-focus-field="y" value="${focus.y}"/></div>
                </div>
                <div class="editor-field-row">
                    <div class="editor-field"><label>Width</label><input type="number" min="0.05" max="1" step="0.01" data-focus-field="w" value="${focus.w}"/></div>
                    <div class="editor-field"><label>Height</label><input type="number" min="0.05" max="1" step="0.01" data-focus-field="h" value="${focus.h}"/></div>
                </div>
                <p class="editor-help">Normalized source coordinates. Use 0, 0, 1, 1 for the full frame. Choose Manual framing to apply this region.</p>
            </div>`}
            ${framingControls("project")}`;
    }

    function framingControls(scope) {
        const shot = selectedShot();
        const inherited = scope === "shot" && !shot.framing;
        const style = scope === "project" ? state.doc.framing : shot.framing || state.doc.framing;
        const images = state.project.assets.filter(asset => asset.kind === "image");
        const mode = inherited ? "" : style.mode;
        return `<div class="inspector-group framing-controls">
            <div class="inspector-group-title">${scope === "project" ? "Project default framing" : "Shot framing"}</div>
            <div class="editor-field"><label>Mode</label><select data-framing-scope="${scope}" data-framing-field="mode">
                ${scope === "shot" ? `<option value="" ${inherited ? "selected" : ""}>Inherit project default</option>` : ""}${options(FRAMING_MODES, mode)}
            </select></div>
            <div class="editor-field"><label>Background</label><select data-framing-scope="${scope}" data-framing-field="background">
                ${options(["solid", "gradient", "image"], style.background)}
            </select></div>
            <div class="editor-field-row">
                <div class="editor-field"><label>Color</label><input type="color" data-framing-scope="${scope}" data-framing-field="backgroundColor" value="${style.backgroundColor}"/></div>
                <div class="editor-field"><label>Gradient end</label><input type="color" data-framing-scope="${scope}" data-framing-field="backgroundEndColor" value="${style.backgroundEndColor}"/></div>
            </div>
            <div class="editor-field"><label>Background image</label><select data-framing-scope="${scope}" data-framing-field="backgroundAsset">
                <option value="">Choose an uploaded image</option>${images.map(asset => `<option value="asset:${esc(asset.name)}" ${style.backgroundAsset === "asset:" + asset.name ? "selected" : ""}>${esc(asset.name)}</option>`).join("")}
            </select></div>
            <div class="editor-field"><label>Foreground size <span class="editor-range-value">${Math.round(style.foregroundScale * 100)}%</span></label>
                <input type="range" min="0.25" max="1.5" step="0.05" data-framing-scope="${scope}" data-framing-field="foregroundScale" value="${style.foregroundScale}"/></div>
            <div class="editor-field"><label>Vertical position <span class="editor-range-value">${Math.round(style.verticalPosition * 100)}%</span></label>
                <input type="range" min="0" max="1" step="0.05" data-framing-scope="${scope}" data-framing-field="verticalPosition" value="${style.verticalPosition}"/></div>
            <div class="editor-field"><label>Blur strength</label><input type="number" min="0" max="50" data-framing-scope="${scope}" data-framing-field="blurStrength" value="${style.blurStrength}"/></div>
            <p class="editor-help">Auto crops reliable speaker shots and preserves code or screen share with blurred fill. Brand and split modes use the selected background.</p>
        </div>`;
    }

    function renderCaptions() {
        const style = state.doc.captionStyle;
        const appearance = style.appearance;
        const fonts = state.project.assets.filter(asset => asset.kind === "font");
        $("captionsTab").innerHTML = `
            <div class="caption-settings">
                <div class="inspector-section-head"><div><span class="editor-eyebrow">Subtitle track</span><h3>Captions</h3></div><span class="editor-count">${state.doc.captions.length}</span></div>
                <div class="editor-field"><label>Style preset</label><select id="captionPreset"><option value="">Custom</option>
                    <option value="spring">Spring</option><option value="minimal">Minimal</option><option value="bold">Bold karaoke</option><option value="clean">Clean code</option>
                </select></div>
                <label class="editor-check"><input type="checkbox" data-style-field="enabled" ${style.enabled ? "checked" : ""}/>Show captions</label>
                <label class="editor-check"><input type="checkbox" data-style-field="uppercase" ${style.uppercase ? "checked" : ""}/>Uppercase text</label>
                <div class="editor-field-row">
                    <div class="editor-field"><label>Animation</label><select data-style-field="template">${options(["static", "pop", "fade", "slide", "karaoke"], style.template)}</select></div>
                    <div class="editor-field"><label>Position</label><select data-style-field="position">${options(["bottom", "middle", "top"], style.position)}</select></div>
                </div>
                <div class="editor-field"><label>Font</label><select id="captionFont"><option value="">Default font</option>
                    ${fonts.map(asset => `<option value="asset:${esc(asset.name)}" ${appearance.fontAsset === "asset:" + asset.name ? "selected" : ""}>${esc(asset.fontFamily || asset.name)}</option>`).join("")}
                </select></div>
                <label class="small-action font-upload" for="fontInput">Upload TTF or OTF font</label><input id="fontInput" type="file" accept=".ttf,.otf" hidden/>
                <div class="editor-field-row caption-spacing-row">
                    <div class="editor-field"><label>Weight</label><select data-appearance-field="fontWeight">${options(["400", "500", "600", "700", "800", "900"], String(appearance.fontWeight))}</select></div>
                    <div class="editor-field"><label>Font size</label><input type="number" min="20" max="160" data-style-field="fontSize" value="${style.fontSize}"/></div>
                </div>
                <div class="editor-field-row">
                    <div class="editor-field"><label>Text</label><input type="color" data-appearance-field="textColor" value="${appearance.textColor}"/></div>
                    <div class="editor-field"><label>Active word</label><input type="color" data-appearance-field="highlightColor" value="${appearance.highlightColor}"/></div>
                </div>
                <div class="editor-field-row">
                    <div class="editor-field"><label>Outline</label><input type="color" data-appearance-field="outlineColor" value="${appearance.outlineColor}"/></div>
                    <div class="editor-field"><label>Background</label><input type="color" data-appearance-field="backgroundColor" value="${appearance.backgroundColor}"/></div>
                </div>
                <div class="editor-field-row three">
                    <div class="editor-field"><label>Outline width</label><input type="number" min="0" max="20" step="0.5" data-appearance-field="outlineWidth" value="${appearance.outlineWidth}"/></div>
                    <div class="editor-field"><label>Shadow</label><input type="number" min="0" max="20" step="0.5" data-appearance-field="shadowDepth" value="${appearance.shadowDepth}"/></div>
                    <div class="editor-field"><label>Box opacity</label><input type="number" min="0" max="1" step="0.05" data-appearance-field="backgroundOpacity" value="${appearance.backgroundOpacity}"/></div>
                </div>
                <div class="editor-field-row">
                    <div class="editor-field"><label>Words per caption</label><input type="number" min="1" max="12" data-style-field="wordsPerCaption" value="${style.wordsPerCaption}"/></div>
                    <div class="editor-field"><label>Safe-area margin</label><input type="number" min="0" max="800" data-style-field="marginBottom" value="${style.marginBottom}"/></div>
                </div>
                <button class="small-action" id="addCaptionBtn">+ Add caption at playhead</button>
            </div>
            <div class="caption-list">${state.doc.captions.map(cue => {
                const active = player.currentTime >= cue.start && player.currentTime <= cue.end;
                return `<div class="caption-item ${active ? "active" : ""}" data-caption-id="${esc(cue.id)}">
                    <div class="caption-item-head">
                        <input type="number" step="0.1" min="0" data-caption-field="startRelative" data-caption-id="${esc(cue.id)}" value="${(cue.start - state.doc.sourceStart).toFixed(2)}"/>
                        <span>to</span>
                        <input type="number" step="0.1" min="0" data-caption-field="endRelative" data-caption-id="${esc(cue.id)}" value="${(cue.end - state.doc.sourceStart).toFixed(2)}"/>
                        <button data-delete-caption="${esc(cue.id)}" title="Delete caption">×</button>
                    </div>
                    <textarea data-caption-field="text" data-caption-id="${esc(cue.id)}">${esc(cue.text)}</textarea>
                </div>`;
            }).join("")}</div>`;
    }

    function renderAudio() {
        const audio = state.doc.audio;
        const musicAssets = state.project.assets.filter(asset => asset.kind === "audio");
        $("audioTab").innerHTML = `
            <div class="inspector-section-head"><div><span class="editor-eyebrow">Sound</span><h3>Audio mix</h3></div></div>
            <div class="inspector-group">
                <div class="editor-field"><label>Source volume <span class="editor-range-value">${Math.round(audio.sourceVolume * 100)}%</span></label>
                    <input type="range" min="0" max="2" step="0.05" data-audio-field="sourceVolume" value="${audio.sourceVolume}"/></div>
                <p class="editor-help">The source audio follows each shot when you split, reorder or duplicate it.</p>
            </div>
            <div class="inspector-group">
                <div class="editor-field"><label>Background music</label><select data-audio-field="musicPath">
                    <option value="">No music</option>${musicAssets.map(asset => `<option value="asset:${esc(asset.name)}" ${audio.musicPath === "asset:" + asset.name ? "selected" : ""}>${esc(asset.name)}</option>`).join("")}
                </select></div>
                <div class="editor-field"><label>Music volume <span class="editor-range-value">${Math.round(audio.musicVolume * 100)}%</span></label>
                    <input type="range" min="0" max="1" step="0.05" data-audio-field="musicVolume" value="${audio.musicVolume}"/></div>
                <p class="editor-help">Music loops under the full export. The draft preview plays source narration; music is included in the final render.</p>
            </div>`;
    }

    function renderAssets() {
        if (!state.project) return;
        const assets = state.project.assets || [];
        $("assetGrid").innerHTML = assets.length ? assets.map(asset => `
            <div class="asset-card">
                ${asset.kind === "image" ? `<img src="${esc(asset.url)}" alt="${esc(asset.name)}"/>` : asset.kind === "video" ? `<video src="${esc(asset.url)}" muted></video>` : asset.kind === "font" ? '<div class="asset-audio-icon">Aa</div>' : '<div class="asset-audio-icon">♪</div>'}
                <div class="asset-card-body"><div class="asset-card-name" title="${esc(asset.name)}">${esc(asset.fontFamily || asset.name)}</div>
                    <button data-use-asset="${esc(asset.name)}" data-asset-kind="${asset.kind}">${asset.kind === "audio" ? "Use as music" : asset.kind === "font" ? "Use for captions" : "Use as B-roll"}</button></div>
            </div>`).join("") : '<div class="inspector-empty">No uploaded assets yet.</div>';
    }

    function pixelsPerSecond() {
        return 14 * state.zoom;
    }

    function renderTimeline() {
        const duration = Math.max(0.1, state.doc.duration);
        const pps = pixelsPerSecond();
        const width = Math.max(1, duration * pps);
        $("timelineCanvas").style.width = `calc(62px + ${width + 50}px)`;
        $("timelineTrack").style.width = width + "px";
        $("timelineCaptionTrack").style.width = width + "px";
        $("timelineTrack").innerHTML = state.doc.shots.map(shot => `
            <div class="timeline-shot ${esc(shot.block)} ${shot.id === state.selectedShotId ? "selected" : ""}"
                 draggable="true" data-shot-id="${esc(shot.id)}" style="left:${shot.in * pps}px;width:${Math.max(5, (shot.out - shot.in) * pps)}px">
                <span class="trim-handle left" data-trim="left" data-shot-id="${esc(shot.id)}"></span>
                <div class="timeline-shot-copy"><strong>${esc(shot.headline || shot.block)}</strong><span>${(shot.out - shot.in).toFixed(1)}s · ${esc(shot.type || "SPEAKER")}</span></div>
                <span class="trim-handle right" data-trim="right" data-shot-id="${esc(shot.id)}"></span>
            </div>`).join("");
        const marks = [];
        const step = duration > 120 ? 15 : duration > 45 ? 10 : 5;
        for (let time = 0; time <= duration; time += step) {
            marks.push(`<span class="ruler-mark" style="left:${time * pps}px">${formatTime(time, false)}</span>`);
        }
        $("timelineRuler").innerHTML = marks.join("");
        $("timelineCaptionTrack").innerHTML = state.doc.captions.map(cue => captionTimelineBar(cue, pps)).join("");
        $("timelineDuration").textContent = formatTime(duration, false);
        updatePlayhead();
    }

    function captionTimelineBar(cue, pps) {
        const midpoint = (cue.start + cue.end) / 2 - state.doc.sourceStart;
        const shot = state.doc.shots.find(item => midpoint >= item.sourceIn && midpoint <= item.sourceIn + (item.out - item.in));
        if (!shot) return "";
        const sourceStart = Math.max(cue.start - state.doc.sourceStart, shot.sourceIn);
        const sourceEnd = Math.min(cue.end - state.doc.sourceStart, shot.sourceIn + (shot.out - shot.in));
        const start = shot.in + sourceStart - shot.sourceIn;
        const end = shot.in + sourceEnd - shot.sourceIn;
        return `<span class="timeline-caption-cue" style="left:${start * pps}px;width:${Math.max(2, (end - start) * pps)}px"></span>`;
    }

    function updatePlayhead() {
        if (!state.doc) return;
        $("timelinePlayhead").style.left = `${62 + state.timelineTime * pixelsPerSecond()}px`;
    }

    function updateTimeUI() {
        $("currentTime").textContent = formatTime(state.timelineTime);
        $("totalTime").textContent = formatTime(state.doc?.duration || 0);
        updatePlayhead();
    }

    function updatePreviewVisuals() {
        const shot = selectedShot();
        if (!shot) return;
        const broll = shot.block === "IMAGE" ? assetFor(shot.imageQuery) : null;
        const videoBroll = broll?.kind === "video";
        const designed = shot.block !== "SOURCE" && shot.block !== "IMAGE";
        const sourceVisible = !designed && !broll;
        player.style.visibility = sourceVisible ? "visible" : "hidden";
        player.muted = shot.block === "OUTRO";
        updateFramingPreview(shot, sourceVisible);
        $("brollPreview").hidden = broll?.kind !== "image";
        if (broll?.kind === "image") $("brollPreview").src = broll.url;
        brollPlayer.hidden = !videoBroll;
        if (videoBroll) {
            if (brollPlayer.getAttribute("src") !== broll.url) {
                brollPlayer.src = broll.url;
                brollPlayer.load();
            }
            syncVideoBroll(shot);
            if (!player.paused) brollPlayer.play().catch(error => toast(error.message));
        } else {
            brollPlayer.pause();
        }
        $("designedPreview").hidden = !designed;
        if (designed) {
            $("designedHeadline").textContent = shot.headline || shot.block.replaceAll("_", " ");
            $("designedSubline").textContent = shot.subline || "";
            $("designedSubline").style.color = /^#[0-9a-f]{6}$/i.test(state.doc.theme || "") ? state.doc.theme : "#6DB33F";
            $("designedLines").textContent = (shot.lines || []).join("\n");
        }
        $("designedBlock").textContent = shot.block.replaceAll("_", " ");
        updateCaptionPreview();
    }

    function updateFramingPreview(shot, visible) {
        const style = shot.framing || state.doc.framing;
        const mode = style.mode === "auto" ? (shot.focus ? "manual" : "blur-fill") : style.mode;
        const stage = $("previewStage");
        const image = assetFor(style.backgroundAsset);
        stage.style.backgroundColor = style.backgroundColor;
        stage.style.backgroundImage = style.background === "gradient"
            ? `linear-gradient(180deg,${style.backgroundColor},${style.backgroundEndColor})`
            : style.background === "image" && image ? `url("${image.url}")` : "none";
        stage.style.backgroundSize = "cover";
        stage.style.backgroundPosition = "center";
        backdropPlayer.hidden = !visible || mode !== "blur-fill";
        backdropPlayer.style.filter = `blur(${Math.max(3, style.blurStrength / 2)}px)`;
        if (backdropPlayer.hidden) backdropPlayer.pause();
        else if (!player.paused) backdropPlayer.play().catch(() => {});

        Object.assign(player.style, {
            left: "0", top: "0", width: "100%", height: "100%", objectFit: "contain", objectPosition: "50% 50%",
            transform: "none", transformOrigin: "50% 50%"
        });
        if (mode === "smart-crop" || mode === "manual") {
            const focus = shot.focus;
            player.style.objectFit = "cover";
            player.style.objectPosition = focus ? `${(focus.x + focus.w / 2) * 100}% ${(focus.y + focus.h / 2) * 100}%` : "50% 50%";
            player.style.transform = `scale(${shot.zoom || 1})`;
        } else if (mode === "split") {
            Object.assign(player.style, { left: "4%", top: "8%", width: "92%", height: "62%" });
            player.style.transform = `scale(${style.foregroundScale * (shot.zoom || 1)})`;
            player.style.transformOrigin = `50% ${style.verticalPosition * 100}%`;
        } else {
            player.style.transform = `scale(${style.foregroundScale * (shot.zoom || 1)})`;
            player.style.transformOrigin = `50% ${style.verticalPosition * 100}%`;
        }
    }

    function syncVideoBroll(shot) {
        if (brollPlayer.hidden || !Number.isFinite(brollPlayer.duration) || brollPlayer.duration <= 0) return;
        const local = Math.max(0, state.timelineTime - shot.in);
        brollPlayer.currentTime = local % brollPlayer.duration;
    }

    function updateCaptionPreview() {
        const style = state.doc.captionStyle;
        const appearance = style.appearance;
        const cue = state.doc.captions.find(item => player.currentTime >= item.start && player.currentTime <= item.end);
        const element = $("captionPreview");
        if (!style.enabled || !cue) {
            element.hidden = true;
            state.activeCaptionId = null;
            return;
        }
        const changed = state.activeCaptionId !== cue.id;
        state.activeCaptionId = cue.id;
        element.hidden = false;
        element.textContent = style.uppercase ? cue.text.toUpperCase() : cue.text;
        element.style.fontSize = Math.max(9, style.fontSize / 4.2) + "px";
        element.style.fontFamily = appearance.fontFamily ? `"${appearance.fontFamily}",Arial,sans-serif` : "Arial,sans-serif";
        element.style.fontWeight = appearance.fontWeight;
        element.style.color = appearance.textColor;
        element.style.webkitTextStroke = `${appearance.outlineWidth / 4}px ${appearance.outlineColor}`;
        element.style.textShadow = `0 ${appearance.shadowDepth / 4}px ${appearance.shadowDepth / 4}px ${appearance.outlineColor}`;
        element.style.backgroundColor = rgba(appearance.backgroundColor, appearance.backgroundOpacity);
        element.style.padding = appearance.backgroundOpacity > 0 ? ".2em .35em" : "0";
        element.style.borderRadius = ".25em";
        element.style.top = style.position === "top" ? `${style.marginBottom / 19.2}%` : "";
        element.style.bottom = style.position === "bottom" ? `${style.marginBottom / 19.2}%` : "";
        element.className = `caption-preview ${style.position} ${changed ? style.template : ""}`;
    }

    function shotAt(time) {
        return state.doc.shots.find(shot => time >= shot.in && time < shot.out) || state.doc.shots[state.doc.shots.length - 1];
    }

    function seekTimeline(time) {
        if (!state.doc || !Number.isFinite(player.duration)) return;
        state.timelineTime = Math.max(0, Math.min(time, state.doc.duration));
        const shot = shotAt(state.timelineTime === state.doc.duration ? Math.max(0, state.timelineTime - .001) : state.timelineTime);
        if (!shot) return;
        state.selectedShotId = shot.id;
        const local = Math.max(0, Math.min(state.timelineTime - shot.in, shot.out - shot.in - .01));
        const sourceTime = state.doc.sourceStart + shot.sourceIn + local;
        state.seeking = true;
        player.currentTime = sourceTime;
        if (Number.isFinite(backdropPlayer.duration)) backdropPlayer.currentTime = sourceTime;
        renderShotList();
        renderInspector();
        renderTimeline();
        updatePreviewVisuals();
        updateTimeUI();
    }

    function playPause() {
        if (!state.doc) return;
        if (!player.paused || !brollPlayer.paused) {
            player.pause();
            backdropPlayer.pause();
            brollPlayer.pause();
            $("playBtn").textContent = "▶";
            return;
        }
        if (state.timelineTime >= state.doc.duration - .02) seekTimeline(0);
        const shot = selectedShot();
        const broll = shot?.block === "IMAGE" ? assetFor(shot.imageQuery) : null;
        const playback = [player.play()];
        if (!backdropPlayer.hidden) playback.push(backdropPlayer.play());
        if (broll?.kind === "video") {
            syncVideoBroll(shot);
            playback.push(brollPlayer.play());
        }
        Promise.all(playback).then(() => { $("playBtn").textContent = "Ⅱ"; }).catch(error => toast(error.message));
    }

    function stepShot(direction) {
        const index = selectedIndex();
        const next = state.doc.shots[index + direction];
        if (next) seekTimeline(next.in);
    }

    function selectShot(id, seek = true) {
        const shot = state.doc.shots.find(item => item.id === id);
        if (!shot) return;
        state.selectedShotId = id;
        if (seek) seekTimeline(shot.in);
        else {
            renderShotList();
            renderInspector();
            renderTimeline();
            updatePreviewVisuals();
        }
    }

    function switchTab(name, focus = false) {
        state.activeTab = name;
        document.querySelectorAll("[data-tab]").forEach(button => {
            const active = button.dataset.tab === name;
            button.classList.toggle("active", active);
            button.setAttribute("aria-selected", String(active));
            button.tabIndex = active ? 0 : -1;
            if (active && focus) button.focus();
        });
        ["design", "captions", "audio", "assets"].forEach(tab => { $(tab + "Tab").hidden = tab !== name; });
    }

    function updateShotField(field, value) {
        mutate(() => {
            const shot = selectedShot();
            if (field === "duration") {
                const duration = Math.max(.1, Math.min(Number(value), state.doc.sourceDuration));
                shot.out = shot.in + duration;
                normalizeTimeline();
            } else if (field === "sourceIn") {
                shot.sourceIn = Math.max(0, Math.min(Number(value), state.doc.sourceDuration - (shot.out - shot.in)));
            } else if (field === "zoom") {
                shot.zoom = Number(value);
            } else if (field === "lines") {
                shot.lines = value.split("\n").map(line => line.trim()).filter(Boolean);
            } else if (field === "speakers") {
                shot.speakers = value.split(",").map(item => item.trim()).filter(Boolean);
            } else if (["headline", "subline"].includes(field)) {
                shot[field] = value;
            } else {
                shot[field] = value;
            }
        });
    }

    function updateFocusField(field, value) {
        mutate(() => {
            const shot = selectedShot();
            const focus = shot.focus || { x: 0, y: 0, w: 1, h: 1 };
            focus[field] = Number(value);
            focus.x = Math.max(0, Math.min(1, focus.x));
            focus.y = Math.max(0, Math.min(1, focus.y));
            focus.w = Math.max(.05, Math.min(1 - focus.x, focus.w));
            focus.h = Math.max(.05, Math.min(1 - focus.y, focus.h));
            shot.focus = focus;
        });
    }

    function updateFraming(scope, field, value) {
        if (field === "background" && value === "image"
                && !state.project.assets.some(asset => asset.kind === "image")) {
            toast("Upload an image before choosing an image background");
            renderInspector();
            return;
        }
        mutate(() => {
            const shot = selectedShot();
            if (scope === "shot" && field === "mode" && !value) {
                shot.framing = null;
                return;
            }
            const target = scope === "project" ? state.doc.framing
                : (shot.framing = shot.framing || clone(state.doc.framing));
            if (["foregroundScale", "verticalPosition"].includes(field)) target[field] = Number(value);
            else if (field === "blurStrength") target[field] = Number(value);
            else if (field === "backgroundAsset") target[field] = value || null;
            else target[field] = value;
            if (field === "background" && value === "image" && !target.backgroundAsset) {
                const image = state.project.assets.find(asset => asset.kind === "image");
                target.backgroundAsset = image ? "asset:" + image.name : null;
            }
            if (field === "backgroundAsset" && !value && target.background === "image") target.background = "solid";
        });
    }

    function updateAppearance(field, value) {
        mutate(() => {
            state.doc.captionStyle.appearance[field] = ["fontWeight", "outlineWidth", "shadowDepth", "backgroundOpacity"].includes(field)
                ? Number(value) : value;
        });
    }

    function applyCaptionPreset(name) {
        const preset = CAPTION_PRESETS[name];
        if (!preset) return;
        mutate(() => {
            const current = state.doc.captionStyle;
            const fontAsset = current.appearance.fontAsset;
            const fontFamily = current.appearance.fontFamily;
            current.template = preset.template;
            current.uppercase = preset.uppercase;
            current.appearance = { ...preset.appearance, fontAsset, fontFamily };
        });
    }

    function selectCaptionFont(reference) {
        mutate(() => {
            const asset = reference ? assetFor(reference) : null;
            state.doc.captionStyle.appearance.fontAsset = reference || null;
            state.doc.captionStyle.appearance.fontFamily = asset?.fontFamily || null;
        });
    }

    function updateCaption(cueId, field, value) {
        mutate(() => {
            const cue = state.doc.captions.find(item => item.id === cueId);
            if (!cue) return;
            const sourceEnd = state.doc.sourceStart + state.doc.sourceDuration;
            if (field === "text") cue.text = value;
            if (field === "startRelative") cue.start = Math.max(state.doc.sourceStart,
                Math.min(cue.end - .1, state.doc.sourceStart + Number(value)));
            if (field === "endRelative") cue.end = Math.min(sourceEnd,
                Math.max(cue.start + .1, state.doc.sourceStart + Number(value)));
        });
    }

    function addCaption() {
        const shot = selectedShot();
        if (!shot) return;
        const sourceEnd = state.doc.sourceStart + state.doc.sourceDuration;
        const desired = state.doc.sourceStart + shot.sourceIn + Math.max(0, state.timelineTime - shot.in);
        const start = Math.min(desired, sourceEnd - .1);
        mutate(() => {
            state.doc.captions.push({ id: crypto.randomUUID(), start, end: Math.min(start + 2, sourceEnd), text: "New caption" });
            state.doc.captions.sort((a, b) => a.start - b.start);
        });
        switchTab("captions");
    }

    function insertAsset(name, kind) {
        if (kind === "audio") {
            mutate(() => {
                state.doc.audio.musicPath = "asset:" + name;
                if (state.doc.audio.musicVolume === 0) state.doc.audio.musicVolume = .2;
            });
            switchTab("audio");
            return;
        }
        if (kind === "font") {
            const asset = assetFor("asset:" + name);
            mutate(() => {
                state.doc.captionStyle.appearance.fontAsset = "asset:" + name;
                state.doc.captionStyle.appearance.fontFamily = asset?.fontFamily || null;
            });
            switchTab("captions");
            return;
        }
        const shot = selectedShot();
        if (!shot) return;
        mutate(() => {
            shot.block = "IMAGE";
            shot.imageQuery = "asset:" + name;
            shot.type = "SPEAKER";
            shot.kinetic = null;
        });
        switchTab("design");
    }

    async function uploadAsset(file) {
        if (!file) return;
        const data = new FormData();
        data.append("file", file);
        $("assetUploadStatus").textContent = "Uploading " + file.name + "…";
        try {
            const uploaded = await api(`/videos/${config.videoId}/editor/assets`, { method: "POST", body: data });
            const response = await api(`${base}/project`);
            updateProjectMetadata(response);
            renderAudio();
            if (uploaded.kind === "font") {
                mutate(() => {
                    state.doc.captionStyle.appearance.fontAsset = "asset:" + uploaded.name;
                    state.doc.captionStyle.appearance.fontFamily = uploaded.fontFamily;
                });
            } else {
                renderCaptions();
            }
            $("assetUploadStatus").textContent = "Upload complete";
            toast(uploaded.kind === "font" ? "Font added and applied to captions" : "Asset added to this video");
        } catch (error) {
            $("assetUploadStatus").textContent = error.message;
        } finally {
            $("assetInput").value = "";
            if ($("fontInput")) $("fontInput").value = "";
        }
    }

    async function renderVideo() {
        if (!await flushSaves()) return;
        clearAlert();
        try {
            const response = await api(`${base}/render`, { method: "POST" });
            updateProjectMetadata(response);
            toast("Render started — you can keep editing");
            scheduleRenderRefresh();
        } catch (error) {
            showAlert(error.message);
        }
    }

    function scheduleRenderRefresh(delay = 1600) {
        clearTimeout(state.renderTimer);
        state.renderTimer = setTimeout(async () => {
            try {
                const response = await api(`${base}/project`);
                const previous = state.project.status;
                updateProjectMetadata(response);
                if (["QUEUED", "RENDERING"].includes(response.status)) scheduleRenderRefresh();
                if (response.status === "READY" && previous !== "READY") {
                    clearAlert();
                    toast("Your edited video is ready to download");
                }
                if (response.status === "FAILED") showAlert(response.lastError || "Render failed");
            } catch (error) {
                showAlert("Could not refresh render status. Retrying…");
                scheduleRenderRefresh(Math.min(delay * 2, 10000));
            }
        }, delay);
    }

    async function openHistory() {
        $("historyBackdrop").hidden = false;
        $("closeHistoryBtn").focus();
        $("historyList").innerHTML = '<div class="inspector-empty">Loading versions…</div>';
        try {
            const revisions = await api(`${base}/revisions`);
            $("historyList").innerHTML = revisions.map(revision => `
                <div class="history-item"><div><strong>Version ${revision.revision}${revision.revision === state.revision ? " · current" : ""}</strong>
                    <span>${new Date(revision.createdAt).toLocaleString()}</span></div>
                    <button data-restore-revision="${revision.revision}" ${revision.revision === state.revision ? "disabled" : ""}>Restore</button></div>`).join("");
        } catch (error) {
            $("historyList").textContent = error.message;
        }
    }

    async function restoreRevision(revision) {
        if (!await flushSaves()) return;
        try {
            const response = await api(`${base}/revisions/${revision}/restore`, {
                method: "POST", body: JSON.stringify({ revision: state.revision })
            });
            pushUndo();
            state.doc = normalizeDocument(response.document);
            state.revision = response.revision;
            state.selectedShotId = state.doc.shots[0]?.id;
            state.timelineTime = 0;
            updateProjectMetadata(response);
            state.dirty = false;
            $("historyBackdrop").hidden = true;
            setSaveStatus("Version restored");
            renderAll();
            seekTimeline(0);
        } catch (error) {
            showAlert(error.message);
        }
    }

    function startTrim(event) {
        const handle = event.target.closest("[data-trim]");
        if (!handle) return;
        event.preventDefault();
        event.stopPropagation();
        const shot = state.doc.shots.find(item => item.id === handle.dataset.shotId);
        if (!shot) return;
        const before = snapshot();
        const startX = event.clientX;
        const original = clone(shot);
        const side = handle.dataset.trim;
        const pps = pixelsPerSecond();
        const onMove = move => {
            const delta = (move.clientX - startX) / pps;
            const duration = original.out - original.in;
            if (side === "right") {
                const maximum = state.doc.sourceDuration - original.sourceIn;
                const next = Math.max(.1, Math.min(maximum, duration + delta));
                shot.out = shot.in + next;
            } else {
                const next = Math.max(.1, Math.min(original.sourceIn + duration, duration - delta));
                shot.sourceIn = original.sourceIn + duration - next;
                shot.out = shot.in + next;
            }
            normalizeTimeline();
            state.doc.duration = state.doc.shots.reduce((sum, item) => sum + item.out - item.in, 0);
            renderTimeline();
            updateTimeUI();
        };
        const onUp = () => {
            window.removeEventListener("pointermove", onMove);
            window.removeEventListener("pointerup", onUp);
            pushUndo(before);
            renderAll();
            markDirty();
        };
        window.addEventListener("pointermove", onMove);
        window.addEventListener("pointerup", onUp, { once: true });
    }

    function bindEvents() {
        $("undoBtn").addEventListener("click", undo);
        $("redoBtn").addEventListener("click", redo);
        $("historyBtn").addEventListener("click", openHistory);
        $("dismissAlertBtn").addEventListener("click", clearAlert);
        $("closeHistoryBtn").addEventListener("click", () => {
            $("historyBackdrop").hidden = true;
            $("historyBtn").focus();
        });
        $("historyBackdrop").addEventListener("click", event => {
            if (event.target === $("historyBackdrop")) $("historyBackdrop").hidden = true;
        });
        $("historyList").addEventListener("click", event => {
            const button = event.target.closest("[data-restore-revision]");
            if (button) restoreRevision(Number(button.dataset.restoreRevision));
        });
        $("renderBtn").addEventListener("click", renderVideo);
        $("addSourceBtn").addEventListener("click", () => addShot("SOURCE"));
        $("addCardBtn").addEventListener("click", () => addShot("HIGHLIGHT"));
        $("addBrollBtn").addEventListener("click", () => addShot("IMAGE"));
        $("addOutroBtn").addEventListener("click", () => addShot("OUTRO"));
        $("splitBtn").addEventListener("click", splitSelected);
        $("duplicateBtn").addEventListener("click", duplicateSelected);
        $("deleteBtn").addEventListener("click", deleteSelected);
        $("moveLeftBtn").addEventListener("click", () => moveSelected(-1));
        $("moveRightBtn").addEventListener("click", () => moveSelected(1));
        $("playBtn").addEventListener("click", playPause);
        $("previousShotBtn").addEventListener("click", () => stepShot(-1));
        $("nextShotBtn").addEventListener("click", () => stepShot(1));
        $("timelineZoom").addEventListener("input", event => { state.zoom = Number(event.target.value); renderTimeline(); });
        $("assetInput").addEventListener("change", event => uploadAsset(event.target.files[0]));

        const inspectorTabs = document.querySelector(".inspector-tabs");
        inspectorTabs.addEventListener("click", event => {
            const button = event.target.closest("[data-tab]");
            if (button) switchTab(button.dataset.tab);
        });
        inspectorTabs.addEventListener("keydown", event => {
            if (!["ArrowLeft", "ArrowRight", "Home", "End"].includes(event.key)) return;
            event.preventDefault();
            const tabs = [...inspectorTabs.querySelectorAll("[data-tab]")];
            const current = tabs.findIndex(tab => tab.dataset.tab === state.activeTab);
            const next = event.key === "Home" ? 0 : event.key === "End" ? tabs.length - 1
                : (current + (event.key === "ArrowRight" ? 1 : -1) + tabs.length) % tabs.length;
            switchTab(tabs[next].dataset.tab, true);
        });

        $("shotList").addEventListener("click", event => {
            const item = event.target.closest("[data-shot-id]");
            if (item) selectShot(item.dataset.shotId);
        });
        $("timelineTrack").addEventListener("click", event => {
            if (event.target.closest("[data-trim]")) return;
            const item = event.target.closest("[data-shot-id]");
            if (item) {
                const rect = $("timelineTrack").getBoundingClientRect();
                const time = (event.clientX - rect.left) / pixelsPerSecond();
                state.selectedShotId = item.dataset.shotId;
                seekTimeline(time);
            } else {
                const rect = $("timelineTrack").getBoundingClientRect();
                seekTimeline((event.clientX - rect.left) / pixelsPerSecond());
            }
        });
        $("timelineTrack").addEventListener("pointerdown", startTrim);

        [$("shotList"), $("timelineTrack")].forEach(container => {
            container.addEventListener("dragstart", event => {
                const item = event.target.closest("[data-shot-id]");
                if (!item || event.target.closest("[data-trim]")) return;
                state.draggingId = item.dataset.shotId;
                item.classList.add("dragging");
                event.dataTransfer.effectAllowed = "move";
            });
            container.addEventListener("dragend", event => {
                event.target.closest("[data-shot-id]")?.classList.remove("dragging");
                state.draggingId = null;
            });
            container.addEventListener("dragover", event => event.preventDefault());
            container.addEventListener("drop", event => {
                event.preventDefault();
                const item = event.target.closest("[data-shot-id]");
                if (item) reorder(state.draggingId, item.dataset.shotId);
            });
        });

        $("designTab").addEventListener("change", event => {
            if (event.target.dataset.shotField) updateShotField(event.target.dataset.shotField, event.target.value);
            if (event.target.dataset.focusField) updateFocusField(event.target.dataset.focusField, event.target.value);
            if (event.target.dataset.framingField) {
                updateFraming(event.target.dataset.framingScope, event.target.dataset.framingField, event.target.value);
            }
        });
        $("captionsTab").addEventListener("change", event => {
            if (event.target.id === "captionPreset") applyCaptionPreset(event.target.value);
            if (event.target.id === "captionFont") selectCaptionFont(event.target.value);
            if (event.target.id === "fontInput") uploadAsset(event.target.files[0]);
            if (event.target.dataset.appearanceField) updateAppearance(event.target.dataset.appearanceField, event.target.value);
            if (event.target.dataset.styleField) {
                const field = event.target.dataset.styleField;
                const value = event.target.type === "checkbox" ? event.target.checked
                    : ["fontSize", "marginBottom", "wordsPerCaption"].includes(field) ? Number(event.target.value) : event.target.value;
                mutate(() => { state.doc.captionStyle[field] = value; });
            }
            if (event.target.dataset.captionField) updateCaption(event.target.dataset.captionId, event.target.dataset.captionField, event.target.value);
        });
        $("captionsTab").addEventListener("click", event => {
            if (event.target.id === "addCaptionBtn") addCaption();
            const remove = event.target.closest("[data-delete-caption]");
            if (remove) mutate(() => {
                state.doc.captions = state.doc.captions.filter(cue => cue.id !== remove.dataset.deleteCaption);
            });
            const item = event.target.closest(".caption-item[data-caption-id]");
            if (item && !event.target.matches("input,textarea,button")) {
                const cue = state.doc.captions.find(caption => caption.id === item.dataset.captionId);
                if (cue) player.currentTime = cue.start;
            }
        });
        $("audioTab").addEventListener("change", event => {
            const field = event.target.dataset.audioField;
            if (!field) return;
            mutate(() => {
                state.doc.audio[field] = field === "musicPath" ? event.target.value || null : Number(event.target.value);
            });
            player.volume = Math.min(1, state.doc.audio.sourceVolume);
        });
        $("assetsTab").addEventListener("click", event => {
            const button = event.target.closest("[data-use-asset]");
            if (button) insertAsset(button.dataset.useAsset, button.dataset.assetKind);
        });

        player.addEventListener("loadedmetadata", () => seekTimeline(state.timelineTime));
        backdropPlayer.addEventListener("loadedmetadata", () => {
            if (Number.isFinite(player.currentTime)) backdropPlayer.currentTime = player.currentTime;
        });
        player.addEventListener("seeked", () => { state.seeking = false; updateCaptionPreview(); });
        player.addEventListener("pause", () => {
            backdropPlayer.pause();
            brollPlayer.pause();
            $("playBtn").textContent = "▶";
        });
        brollPlayer.addEventListener("loadedmetadata", () => {
            const shot = selectedShot();
            if (shot) syncVideoBroll(shot);
        });
        player.addEventListener("timeupdate", () => {
            updateCaptionPreview();
            if (state.seeking || player.paused || !state.doc) return;
            const shot = selectedShot();
            if (!shot) return;
            const local = player.currentTime - state.doc.sourceStart - shot.sourceIn;
            if (local >= (shot.out - shot.in) - .04) {
                const next = state.doc.shots[selectedIndex() + 1];
                if (next) seekTimeline(next.in);
                else {
                    player.pause();
                    state.timelineTime = state.doc.duration;
                    updateTimeUI();
                }
                return;
            }
            state.timelineTime = shot.in + Math.max(0, local);
            updateTimeUI();
        });

        document.addEventListener("keydown", event => {
            if (event.key === "Escape" && !$("historyBackdrop").hidden) {
                $("historyBackdrop").hidden = true;
                $("historyBtn").focus();
                return;
            }
            if (event.target.matches("input,textarea,select,button,a") || event.target.isContentEditable) return;
            if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === "z") {
                event.preventDefault();
                if (event.shiftKey) redo(); else undo();
            } else if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === "y") {
                event.preventDefault(); redo();
            } else if (event.code === "Space") {
                event.preventDefault(); playPause();
            } else if (event.key.toLowerCase() === "s") {
                event.preventDefault(); splitSelected();
            } else if (event.key === "Delete" || event.key === "Backspace") {
                event.preventDefault(); deleteSelected();
            }
        });

        window.addEventListener("beforeunload", event => {
            if (state.dirty) {
                event.preventDefault();
                event.returnValue = "";
            }
        });
    }

    bindEvents();
    loadProject();
})();
