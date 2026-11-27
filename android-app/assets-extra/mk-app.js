/* Доработки игры внутри приложения Android: звук при сворачивании, сохранение в файл, кнопка 🔔. */
(function () {
    // запоминаем звуковые контексты игры, чтобы музыка не играла в свёрнутом приложении
    var sounds = [];
    ['AudioContext', 'webkitAudioContext'].forEach(function (name) {
        var Base = window[name];
        if (!Base) return;
        window[name] = class extends Base {
            constructor(options) { super(options); sounds.push(this); }
        };
    });
    window.mkSound = function (on) {
        sounds.forEach(function (c) {
            if (c.state !== 'closed') (on ? c.resume() : c.suspend()).catch(function () {});
        });
    };

    // WebView сам не скачивает файлы, созданные страницей: передаём их приложению
    var blobs = new Map(), create = URL.createObjectURL.bind(URL);
    URL.createObjectURL = function (blob) {
        var url = create(blob);
        if (blob instanceof Blob) blobs.set(url, blob);
        return url;
    };
    function save(a) {
        var blob = a.download && blobs.get(a.href);
        if (!blob) return false;
        var reader = new FileReader();
        reader.onload = function () { MKApp.save(a.download, String(reader.result).split(',')[1] || ''); };
        reader.readAsDataURL(blob);
        return true;
    }
    var click = HTMLAnchorElement.prototype.click;
    HTMLAnchorElement.prototype.click = function () { if (!save(this)) click.call(this); };
    document.addEventListener('click', function (e) {
        var a = e.target.closest && e.target.closest('a[download]');
        if (a && save(a)) e.preventDefault();
    }, true);

    document.addEventListener('DOMContentLoaded', function () {
        var b = document.createElement('button');
        b.type = 'button';
        b.textContent = '🔔';
        b.setAttribute('aria-label', 'Уведомления и обновление');
        b.className = 'mk-bell';
        // в приложении обе круглые кнопки стоят наверху справа, чтобы не закрывать нижнее меню игры
        var css = document.createElement('style');
        css.textContent = '.mk-bell{position:fixed;z-index:2147483000;top:8px;right:54px;width:36px;height:36px;border-radius:50%;' +
            'border:1px solid rgba(255,255,255,.6);background:rgba(0,0,0,.45);color:#fff;font-size:17px;padding:0}' +
            'html .mma-fab{top:8px;right:10px;left:auto;bottom:auto;width:36px;height:36px;font-size:18px}';
        document.head.appendChild(css);
        b.onclick = function () { MKApp.menu(); };
        document.body.appendChild(b);
    });
})();
