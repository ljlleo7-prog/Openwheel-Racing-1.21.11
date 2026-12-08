// RGB distance uses the largest channel difference. Zero matches exactly.
function keepPixel(data, offset, key, tolerance) {
    return !key || Math.max(
        Math.abs(key[0] - data[offset]),
        Math.abs(key[1] - data[offset + 1]),
        Math.abs(key[2] - data[offset + 2])
    ) > tolerance;
}

export function cropPicture(image, crop, key, tolerance, width = crop.w, height = crop.h) {
    const output = new ImageData(width, height);
    for (let y = 0; y < height; y++) {
        const row = (crop.y + Math.floor(y * crop.h / height)) * image.width;
        for (let x = 0; x < width; x++) {
            const from = (row + crop.x + Math.floor(x * crop.w / width)) * 4;
            if (!image.data[from + 3] || !keepPixel(image.data, from, key, tolerance)) continue;
            const to = (y * width + x) * 4;
            for (let channel = 0; channel < 4; channel++) output.data[to + channel] = image.data[from + channel];
        }
    }
    return output;
}

export function preparePicture(image) {
    const dialog = document.getElementById('picture-import');
    const form = dialog.querySelector('form');
    const canvas = dialog.querySelector('canvas');
    const context = canvas.getContext('2d');
    const field = name => form.elements.namedItem(name);
    const full = {x:0, y:0, w:image.width, h:image.height};
    const scale = Math.min(1, 720 / image.width, 400 / image.height);
    canvas.width = Math.max(1, Math.round(image.width * scale));
    canvas.height = Math.max(1, Math.round(image.height * scale));
    let crop = {...full}, start = null, picking = false;
    const reset = dialog.querySelector('#reset-crop');
    const pick = dialog.querySelector('#pick-import-color');
    field('keyEnabled').checked = false;
    field('keyColor').value = '#ffffff';
    field('tolerance').value = 0;

    function key() {
        if (!field('keyEnabled').checked) return null;
        const rgb = Number.parseInt(field('keyColor').value.slice(1),16);
        return [rgb >> 16, rgb >> 8 & 255, rgb & 255];
    }
    function draw() {
        for (const name of Object.keys(crop)) field(name).value = crop[name];
        context.putImageData(cropPicture(image, full, key(), +field('tolerance').value, canvas.width, canvas.height), 0, 0);
        const sx = canvas.width / image.width, sy = canvas.height / image.height;
        const x = crop.x * sx, y = crop.y * sy, w = crop.w * sx, h = crop.h * sy;
        if (crop.w === full.w && crop.h === full.h) return;
        context.fillStyle = '#080c12ac';
        context.beginPath(); context.rect(0, 0, canvas.width, canvas.height); context.rect(x, y, w, h);
        context.fill('evenodd');
        context.strokeStyle = '#a8ed80'; context.strokeRect(x, y, w, h);
    }
    function sample(event) {
        const rect = canvas.getBoundingClientRect();
        return {
            x: Math.max(0, Math.min(image.width - 1, Math.floor((event.clientX - rect.left) * image.width / rect.width))),
            y: Math.max(0, Math.min(image.height - 1, Math.floor((event.clientY - rect.top) * image.height / rect.height)))
        };
    }
    function setPicking(value) {
        picking = value;
        pick.setAttribute('aria-pressed', String(value));
        canvas.classList.toggle('picking', value);
    }
    reset.onclick = () => { crop = {...full}; draw(); };
    pick.onclick = () => setPicking(!picking);
    canvas.onpointerdown = event => {
        if (event.button !== 0) return;
        const point = sample(event);
        if (picking) {
            const offset = (point.y * image.width + point.x) * 4;
            field('keyColor').value = '#' + [...image.data.subarray(offset, offset + 3)].map(value => value.toString(16).padStart(2,'0')).join('');
            field('keyEnabled').checked = true;
            setPicking(false); draw(); return;
        }
        start = point;
        canvas.setPointerCapture(event.pointerId);
    };
    canvas.onpointermove = event => {
        if (!start) return;
        const end = sample(event);
        crop = {x:Math.min(start.x,end.x), y:Math.min(start.y,end.y), w:Math.abs(start.x-end.x)+1, h:Math.abs(start.y-end.y)+1};
        draw();
    };
    canvas.onpointerup = canvas.onpointercancel = canvas.onlostpointercapture = () => { start = null; };
    form.oninput = event => {
        if (event.target.name === 'tolerance' || event.target.name === 'keyEnabled') draw();
        if (event.target.name === 'keyColor') { field('keyEnabled').checked = true; draw(); }
    };
    form.onchange = event => {
        if (!Object.hasOwn(crop, event.target.name)) return;
        for (const [name, min, max] of [['x',0,full.w-1], ['y',0,full.h-1], ['w',1,full.w], ['h',1,full.h]]) {
            crop[name] = Math.max(min, Math.min(max, Math.round(+field(name).value)));
        }
        crop.w = Math.min(crop.w,full.w-crop.x);
        crop.h = Math.min(crop.h,full.h-crop.y);
        draw();
    };
    setPicking(false);
    draw();
    dialog.returnValue = '';
    return new Promise(resolve => {
        dialog.addEventListener('close', () => {
            const selectedKey = key();
            reset.onclick = pick.onclick = canvas.onpointerdown = canvas.onpointermove = null;
            canvas.onpointerup = canvas.onpointercancel = canvas.onlostpointercapture = null;
            form.oninput = form.onchange = null;
            resolve(dialog.returnValue !== 'import' ? null : {
                crop, key:selectedKey, tolerance:+field('tolerance').value,
                changed:crop.w !== full.w || crop.h !== full.h || !!selectedKey
            });
        }, {once:true});
        dialog.showModal();
    });
}
