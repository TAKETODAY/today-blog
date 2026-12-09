import { useSiteSettings } from "@/components/hooks";
import { useSiteTranslation } from '@/utils/use-site-translation';

export default () => {
  const t = useSiteTranslation();
  // @ts-ignore
  const [siteSettings] = useSiteSettings()
  return (
      <footer className="ant-layout-footer" style={{ padding: 0, textAlign: 'center' }}>
        <div className="ant-pro-global-footer">
          <div className="ant-pro-global-footer-links">
            <a title="Harry Yang" target="_blank" href="https://taketoday.cn" rel="noreferrer">{t('interface.poweredByHarryYang')}</a>
          </div>
          <div className="ant-pro-global-footer-copyright">
            {siteSettings['site.copyright']}
          </div>
        </div>
      </footer>
  )
}
//
// export default () => {
//   const [siteSettings] = useSiteSettings()
//   return (
//       <DefaultFooter
//           copyright={siteSettings['site.copyright']}
//           links={[
//             {
//               key: 'TODAY BLOG',
//               title: 'Powered By TODAY',
//               href: 'https://taketoday.cn',
//               blankTarget: true,
//             }
//           ]}
//       />
//   )
//   // (
//   //     <footer className="ant-layout-footer" style={{ padding: 0 }}>
//   //       <div className="ant-pro-global-footer">
//   //         <div className="ant-pro-global-footer-links">
//   //           <a title="Harry Yang" target="_blank" href="https://taketoday.cn" rel="noreferrer">由 Harry Yang 提供技术支持</a>
//   //         </div>
//   //         <div className="ant-pro-global-footer-copyright">
//   //           {siteSettings['site.copyright']}
//   //         </div>
//   //       </div>
//   //     </footer>
//   //   )
// }
