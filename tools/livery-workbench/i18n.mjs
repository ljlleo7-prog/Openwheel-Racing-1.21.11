// UI strings stay separate from saved projects, filenames, and image data.
const zh = {
    'Import picture':'导入图片', 'Import':'导入', 'Drag to crop':'拖动裁剪', 'Reset crop':'重置裁剪',
    'Crop X':'裁剪 X 坐标', 'Crop Y':'裁剪 Y 坐标', 'Crop width':'裁剪宽度', 'Crop height':'裁剪高度',
    'Transparent color':'透明色', 'Pick from image':'从图中取色', 'Tolerance':'容差',
    '/ Livery editor':'/ 涂装编辑器', 'Openwheel — Livery Workbench':'Openwheel — 涂装编辑器',
    'Language':'语言', 'Open project':'打开工程', 'Save project':'保存工程', 'Export PNG':'导出 PNG',
    'Unsaved':'未保存', 'Saved':'已保存', 'Render':'显示', 'Picture':'贴图', 'Face colors':'面颜色', 'Preset':'预设',
    'Palette':'配色', 'Atlas':'贴图', 'Lighting':'光照', 'Wireframe':'线框', 'Pixel proof':'像素校验', 'Save view':'保存视图',
    'Verification':'校验', 'Left':'左侧', 'Right':'右侧', 'Top':'顶部', 'Front':'前方',
    'Place picture on car':'在车身贴图', 'Edit on car':'编辑车身贴图', 'Focus panel':'放大面片', 'Fit to panel':'适配面片',
    '＋ Add picture':'＋ 添加图片', 'Paste image':'粘贴图片', 'Open atlas PNG':'打开贴图 PNG',
    'Color':'颜色', 'Size':'大小', 'Fill shapes':'填充', 'Add text':'添加文字',
    'Move':'移动', 'Brush':'画笔', 'Erase':'橡皮', 'Line':'直线', 'Box':'矩形', 'Oval':'椭圆', 'Pick':'取色', 'Panel':'面片',
    'Panel guides':'面片边界', 'Zoom':'缩放', 'Fit':'适配', 'Atlas zoom percent':'贴图缩放百分比',
    'Layers':'图层', 'No layers':'无图层', 'Transform':'变换', 'W':'宽', 'H':'高', 'Angle':'角度', 'Opacity':'不透明度',
    'Flip ↔':'水平翻转', 'Flip ↕':'垂直翻转', 'Fit atlas':'适配贴图', 'Help':'帮助', 'Controls':'操作', 'Close':'关闭',
    'Text':'文字', 'Cancel':'取消', 'Apply':'应用', 'Drag to move':'拖动以移动', 'Move picture onto the car':'将图片移到车身上',
    'Move picture on car':'移动贴在车身上的图片', 'Resize picture on car':'调整车身图片大小',
    'Rotate picture left':'向左旋转图片', 'Rotate picture right':'向右旋转图片',
    'Undo (Ctrl/Cmd+Z)':'撤销 (Ctrl/Cmd+Z)', 'Redo (Ctrl/Cmd+Shift+Z)':'重做 (Ctrl/Cmd+Shift+Z)',
    'Select and move (V)':'选择与移动 (V)', 'Paintbrush (B)':'画笔 (B)', 'Erase on selected image (E)':'擦除所选图片 (E)',
    'Line (L)':'直线 (L)', 'Rectangle (R)':'矩形 (R)', 'Ellipse (O)':'椭圆 (O)', 'Color picker (I)':'取色 (I)', 'Select body panel (P)':'选择车身面片 (P)',
    'Bring forward':'上移', 'Send backward':'下移', 'Duplicate selected layer':'复制图层', 'Delete selected layer':'删除图层',
    'Hide layer':'隐藏图层', 'Show layer':'显示图层', 'image':'图片', 'stroke':'笔画', 'rect':'矩形', 'ellipse':'椭圆', 'line':'直线', 'text':'文字', 'surface':'车身笔画', 'projection':'投影图片',
    'Pasted image':'粘贴的图片', 'Custom / default':'自定义 / 默认', ' copy':' 副本', 'Paint on car':'车身绘画', 'Erase on car':'车身擦除',
    '3D livery renderer':'三维涂装预览', 'Picture and paint editor':'图片与绘画编辑器', 'Drawing tools':'绘画工具',
    'Livery atlas drawing canvas':'涂装贴图画布', 'Drawing and selection controls':'绘画与选择控件',
    'Car: left-drag to paint; right-drag or Alt-drag to orbit.':'车身：左键拖动画画；右键或 Alt+拖动旋转视角。',
    'Place picture on car: paste or drop, move and resize, then Apply. Enter applies; Esc cancels.':'车身贴图：粘贴或拖入图片，移动并调整大小后应用。Enter 应用，Esc 取消。',
    'Atlas: wheel to zoom at the pointer; Space-drag or middle-drag to pan. Enter any zoom percentage; Fit resets the view.':'贴图：滚轮围绕鼠标缩放；空格+拖动或中键拖动平移。可输入任意缩放百分比；适配重置视图。',
    'Ctrl/Cmd+V: paste. Ctrl/Cmd+Z: undo. Ctrl/Cmd+Shift+Z: redo.':'Ctrl/Cmd+V：粘贴。Ctrl/Cmd+Z：撤销。Ctrl/Cmd+Shift+Z：重做。',
    'Export PNG → Import atlas in the mod → Save. Save project keeps editable layers.':'导出 PNG → 在模组中导入贴图 → 保存。保存工程可保留可编辑图层。',
    'Apply or cancel picture placement first.':'请先应用或取消图片放置。', 'Color sampled.':'已取色。', 'Select a layer to erase.':'请选择要擦除的图层。',
    'Atlas opened.':'已打开贴图。', 'Picture added.':'已添加图片。', 'Copy an image or choose Add picture.':'请复制图片或选择“添加图片”。',
    'No image in clipboard.':'剪贴板中没有图片。', 'Clipboard blocked. Use Ctrl/Cmd+V or Add picture.':'无法访问剪贴板，请使用 Ctrl/Cmd+V 或添加图片。',
    'PNG exported. In the mod: Import atlas → Save.':'PNG 已导出。在模组中：导入贴图 → 保存。', 'Project opened.':'已打开工程。',
    'Enable WebGL to place pictures on the car.':'请启用 WebGL 以在车身贴图。', 'Choose a picture first.':'请先选择图片。',
    'Drag to move; corner to resize. Enter applies; Esc cancels.':'拖动移动，拖角缩放。Enter 应用，Esc 取消。',
    'Move the picture onto a paintable surface.':'请将图片移到可绘制的表面上。', 'Picture applied.':'图片已应用。', 'Placement cancelled.':'已取消放置。',
    'Painting.':'绘制中。', 'This surface cannot be painted.':'此表面无法绘制。', 'Panel selected.':'已选择面片。',
    'Pixel check failed. See Verification.':'像素校验失败，请查看校验详情。', 'Pixel check passed.':'像素校验通过。', 'Palette updated.':'已更新配色。',
    'Maximum image dimensions are 4096 × 4096.':'图片尺寸不能超过 4096 × 4096。', 'Maximum image size is 16 MiB.':'图片大小不能超过 16 MiB。',
    'An atlas must be exactly 1024 × 1024. Use Add picture for other sizes.':'贴图尺寸必须为 1024 × 1024，其他尺寸请使用“添加图片”。',
    'Project is too large.':'工程文件过大。', 'Invalid livery project.':'无效的涂装工程。', 'Invalid layer data.':'图层数据无效。',
    'Invalid brush stroke.':'笔画数据无效。', 'Invalid surface stroke':'车身笔画无效', 'Invalid projected picture':'投影图片无效',
    'Project images must be embedded.':'工程图片必须内嵌。', 'Invalid atlas image.':'贴图图片无效。',
    'Invalid base atlas dimensions.':'基础贴图尺寸无效。', 'Invalid projection atlas dimensions.':'投影贴图尺寸无效。'
};
let language = 'en';
export function translate(message) {
    const value = String(message);
    if(language === 'en')return value;
    if(Object.hasOwn(zh,value))return zh[value];
    const numbered = /^(Stroke|Rect|Ellipse|Line|Text|Surface|Projection|Image) (\d+)$/.exec(value);
    if(numbered)return `${zh[numbered[1].toLowerCase()]} ${numbered[2]}`;
    for(const [prefix,translation] of [['Could not open project: ','无法打开工程：'],['Could not project the picture: ','无法投影图片：'],['Could not paint this view: ','无法绘制此视角：']]){
        if(value.startsWith(prefix))return translation+translate(value.slice(prefix.length));
    }
    return value.replace(/([\d,]+) checks passed/g,'$1 项通过')
        .replace(/faces/g,'面').replace(/paintable panels/g,'可绘制面片').replace(/panels/g,'面片')
        .replace(/Java model/g,'Java 模型').replace(/Renderer/g,'渲染器')
        .replace(/Java alpha \/ fit reference vectors passed/g,'Java 透明度与适配校验通过')
        .replace(/RGBA channels checked; /g,'个 RGBA 通道；').replace(/ mismatches\./g,' 处不一致。');
}
export function uiText(element, message) {
    element.dataset.uiMessage = String(message);
    element.textContent = translate(message);
}
export function initLanguage(onChange) {
    const texts=[], attributes=[];
    const walker=document.createTreeWalker(document.body,NodeFilter.SHOW_TEXT);
    while(walker.nextNode()){
        const node=walker.currentNode;
        if(!node.textContent.trim() || node.parentElement.closest('script,style,[data-ui-message],#language,#layer-list,#palette'))continue;
        texts.push([node,node.textContent]);
    }
    for(const element of document.querySelectorAll('[title],[aria-label]')){
        for(const key of ['title','aria-label'])if(element.hasAttribute(key))attributes.push([element,key,element.getAttribute(key)]);
    }
    const select=document.getElementById('language');
    let stored;try{stored=localStorage.getItem('owr-livery-language');}catch{}
    select.value=stored==='zh-CN'||(!stored&&navigator.language.startsWith('zh'))?'zh-CN':'en';
    function apply(){
        language=select.value;document.documentElement.lang=language;
        document.title=translate('Openwheel — Livery Workbench');
        for(const [node,source] of texts)if(node.isConnected)node.textContent=source.replace(source.trim(),translate(source.trim()));
        for(const [element,key,source] of attributes)element.setAttribute(key,translate(source));
        for(const element of document.querySelectorAll('[data-ui-message]'))element.textContent=translate(element.dataset.uiMessage);
        try{localStorage.setItem('owr-livery-language',language);}catch{}
        onChange();
    }
    select.addEventListener('change',apply);apply();
}
