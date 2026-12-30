// Convierte el JavaScript de web/index.html para WebView desde Chromium 70 y lo deja en los assets.
import {execFileSync} from 'node:child_process';
import {readFileSync, writeFileSync} from 'node:fs';
const url = f => new URL(f, import.meta.url);
const html = readFileSync(url('index.html'), 'utf8');
const a = html.lastIndexOf('<script>') + 8, b = html.lastIndexOf('</script>');
const js = execFileSync('npx', ['-y', 'esbuild@0.25.12', '--loader=js', '--target=chrome70', '--charset=utf8'], {input: html.slice(a, b), encoding: 'utf8'});
writeFileSync(url('../app/src/main/assets/index.html'), html.slice(0, a) + '\n' + js + html.slice(b));
