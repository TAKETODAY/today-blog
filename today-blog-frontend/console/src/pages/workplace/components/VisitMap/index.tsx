import React, { useEffect, useMemo, useState } from 'react';
import { Alert, Button, Empty, Spin, Table, Typography } from 'antd';
import { registerMap } from 'echarts';
import ReactEcharts from 'echarts-for-react';
import { http } from '@/utils/http';
import { getDisplayLocale } from '@/utils/site-format';
import { useSiteTranslation } from '@/utils/use-site-translation';
import world from './world.json';
import styles from './style.less';

type LocationPageViews = {
  country: string;
  province: string | null;
  city: string | null;
  pv: number;
};

type VisitGeography = { locations: LocationPageViews[]; unknownPv: number };
type RegionCount = { key: string; name: string; pv: number };

const MAP_NAME = 'today-visit-world';
registerMap(MAP_NAME, JSON.stringify(world));

const normalize = (name: string) => name.normalize('NFKC').trim().toLowerCase();
const features = new Map(world.features.map(({ properties }) => [properties.name, properties]));
const regionCodes = new Map<string, string>();
for (const { name, iso2, aliases } of features.values()) {
  for (const alias of [name, ...(iso2 === '-99' ? [] : [iso2]), ...aliases]) {
    regionCodes.set(normalize(alias), name);
  }
}
for (const [alias, code] of Object.entries({
  中国: 'CHN', 台灣: 'TWN', 台湾: 'TWN', 中国台湾: 'TWN', 中國台灣: 'TWN', 中国台湾省: 'TWN',
  韩国: 'KOR', 朝鲜: 'PRK', 英国: 'GBR', 'United States': 'USA', 'Russian Federation': 'RUS',
  'United Kingdom': 'GBR', Czechia: 'CZE',
})) {
  regionCodes.set(normalize(alias), code);
}

function countryKey(country: string) {
  const name = normalize(country);
  return regionCodes.get(name) ?? `other:${name}`;
}

function aggregate(rows: LocationPageViews[], identify: (row: LocationPageViews) => { key: string; name: string }) {
  const counts = new Map<string, RegionCount>();
  for (const row of rows) {
    const { key, name } = identify(row);
    const existing = counts.get(key);
    if (existing) {
      existing.pv += row.pv;
    }
    else {
      counts.set(key, { key, name, pv: row.pv });
    }
  }
  return Array.from(counts.values()).sort((a, b) => b.pv - a.pv || a.name.localeCompare(b.name));
}

function GeographyMap({ data }: { data: VisitGeography }) {
  const t = useSiteTranslation();
  const locale = getDisplayLocale();
  const [selected, setSelected] = useState<string>();
  const countryNames = useMemo(() => new Intl.DisplayNames(locale, { type: 'region' }), [locale]);
  const numbers = useMemo(() => new Intl.NumberFormat(locale), [locale]);
  const countries = useMemo(() => aggregate(data.locations, ({ country }) => {
    const key = countryKey(country);
    const feature = features.get(key);
    const name = feature && feature.iso2 !== '-99' ? countryNames.of(feature.iso2) : country;
    return { key, name: name ?? country };
  }), [data.locations, countryNames]);
  const selectedCountry = countries.find(country => country.key === selected);
  const subregions = selectedCountry ? aggregate(data.locations.filter(row => countryKey(row.country) === selected), row => {
    const name = [row.province, row.city !== row.province ? row.city : null].filter(Boolean).join(' · ')
      || t('workplace.visitMapUnknownArea');
    return { key: JSON.stringify([row.province, row.city]), name };
  }) : [];

  const mapData = countries.filter(country => features.has(country.key));
  const counts = new Map(mapData.map(country => [country.key, country]));
  const max = mapData[0]?.pv ?? 1;
  const option = {
    tooltip: {
      trigger: 'item',
      renderMode: 'richText',
      formatter: ({ name }: { name: string }) => {
        const country = counts.get(name);
        return country ? `${country.name}: ${numbers.format(country.pv)} PV` : '';
      },
    },
    series: [{
      type: 'map',
      map: MAP_NAME,
      zoom: 1.15,
      selectedMode: false,
      itemStyle: { areaColor: '#e8edf2', borderColor: '#fff', borderWidth: 0.5 },
      emphasis: { label: { show: false }, itemStyle: { areaColor: '#73a8d1' } },
      data: mapData.map(country => ({
        name: country.key,
        value: country.pv,
        itemStyle: {
          areaColor: `rgba(51, 122, 183, ${0.28 + 0.72 * Math.sqrt(country.pv / max)})`,
          ...(selected === country.key ? { borderColor: '#194f7d', borderWidth: 1.5 } : {}),
        },
      })),
    }],
  };

  if (countries.length === 0 && data.unknownPv === 0) {
    return <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={t('workplace.statisticsEmpty')}/>;
  }

  return <>
    {mapData.length > 0 && <div className={styles.mapFrame}>
      <ReactEcharts option={option} notMerge style={{ height: '100%' }}
                    onEvents={{ click: ({ name }: { name: string }) => {
                      if (counts.has(name)) {
                        setSelected(name);
                      }
                    } }}/>
      <div className={styles.legend}>
        <span>{t('workplace.visitMapLess')}</span>
        <span className={styles.scale} aria-hidden="true"/>
        <span>{t('workplace.visitMapMore')}</span>
      </div>
    </div>}
    {countries.length > 0 && <>
      <div className={styles.rankingHeader}>
        <Typography.Text strong>{selectedCountry?.name ?? t('workplace.visitMapRanking')}</Typography.Text>
        {selectedCountry && <Button type="link" size="small" onClick={() => setSelected(undefined)}>
          {t('workplace.visitMapAllRegions')}
        </Button>}
      </div>
      <Table<RegionCount>
        key={selectedCountry?.key ?? 'countries'}
        size="small"
        tableLayout="fixed"
        dataSource={selectedCountry ? subregions : countries}
        pagination={{ pageSize: 6, hideOnSinglePage: true, showSizeChanger: false }}
        columns={[
          {
            title: t(selectedCountry ? 'workplace.visitMapProvinceCity' : 'workplace.visitMapCountry'),
            dataIndex: 'name',
            render: (name: string, row) => selectedCountry ? name :
              <Button className={styles.regionButton} type="link" onClick={() => setSelected(row.key)}>{name}</Button>,
          },
          { title: 'PV', dataIndex: 'pv', width: '30%', align: 'right', render: (value: number) => numbers.format(value) },
        ]}
      />
    </>}
    {data.unknownPv > 0 && <Typography.Text type="secondary" className={styles.unknown}>
      {t('workplace.visitMapUnknown', { count: numbers.format(data.unknownPv) })}
    </Typography.Text>}
  </>;
}

export default function VisitMap({ from, to }: { from?: string; to?: string }) {
  const t = useSiteTranslation();
  const [data, setData] = useState<VisitGeography>();
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    const controller = new AbortController();
    setFailed(false);
    const params = from && to ? { from, to } : undefined;
    http.get<VisitGeography>('/api/console/statistics/visit-geography', { params, signal: controller.signal })
      .then(response => {
        if (!controller.signal.aborted) {
          setData(response.data);
        }
      })
      .catch(() => {
        if (!controller.signal.aborted) {
          setFailed(true);
        }
      });
    return () => controller.abort();
  }, [from, to]);

  return <section className={styles.section} aria-label={t('workplace.visitMap')}>
    <Typography.Title level={4}>{t('workplace.visitMap')}</Typography.Title>
    {failed && <Alert showIcon type="error" message={t('workplace.visitMapError')}
                      description={data && t('workplace.statisticsShowingPrevious')}/>}
    {!data && !failed && <Spin/>}
    {data && <GeographyMap data={data}/>}
  </section>;
}
