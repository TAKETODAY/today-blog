import path from 'path';
import type { IApi } from '@umijs/max';

export default function umiTemp(api: IApi) {
  if (api.name !== 'dev') {
    return;
  }

  // max setup 会清空 .umi；开发服务不能和它共用生成目录。
  const directory = process.env.CONSOLE_E2E === '1' ? '.umi-e2e' : '.umi-dev';
  api.modifyPaths(paths => ({ ...paths, absTmpPath: path.join(paths.absSrcPath, directory) }));

  // Umi 在 modifyPaths 前就解析了配置，必须让 @@ 与生成目录指向同一份模块。
  api.modifyConfig({
    stage: 1,
    fn(config, { paths }) {
      return {
        ...config,
        alias: { ...config.alias, '@@': path.join(paths.absSrcPath, directory) },
        // Webpack 缓存会保留模块解析结果，不能跨生成目录复用。
        cacheDirectoryPath: path.join(paths.absNodeModulesPath, '.cache', directory),
      };
    },
  });
}
