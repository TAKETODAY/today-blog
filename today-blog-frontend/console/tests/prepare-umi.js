const fs = require('fs');
const path = require('path');
const { execFileSync } = require('child_process');

const root = path.resolve(__dirname, '..');
const generated = ['core/plugin.ts', 'core/route.tsx', 'exports.ts', 'plugin-locale/localeExports.ts', 'umi.ts'];

// 测试使用 setup 的生成文件，与开发服务的 .umi-dev 独立。
if (!generated.every(file => fs.existsSync(path.join(root, 'src/.umi', file)))) {
  execFileSync(process.platform === 'win32' ? 'max.cmd' : 'max', ['setup'], {
    cwd: root,
    stdio: 'inherit',
  });
}
