/*
 * Original Author -> Harry Yang (taketoday@foxmail.com) https://taketoday.cn
 * Copyright © TODAY & 2017 - 2023 All Rights Reserved.
 *
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS HEADER
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see [http://www.gnu.org/licenses/]
 */

import React, { useCallback, useEffect, useState } from 'react';
import { Alert, Button, Card, DatePicker, Empty, Spin } from 'antd';
import moment from 'moment';
import FieldStatistics from '../FieldStatistics';
import PageViewStatistics from '../PageViewStatistics';
import VisitMap from '../VisitMap';
import { http } from '@/utils/http';
import { useSiteTranslation } from '@/utils/use-site-translation';
import styles from './style.less';

const DATE_FORMAT = 'YYYY-MM-DD';

type DateRange = [moment.Moment, moment.Moment];
type Counts = Record<string, number>;
type DailyPageViews = import('../PageViewStatistics').DailyPageViews;
type StatisticsData = { pv: DailyPageViews; os: Counts; browser: Counts };

function recentRange(amount: number, unit: 'weeks' | 'months' | 'years'): DateRange {
  const end = moment().startOf('day');
  return [end.clone().subtract(amount, unit).add(1, 'day'), end];
}

function StatisticsCharts({ from, to, onRestore }: { from?: string; to?: string; onRestore: () => void }) {
  const t = useSiteTranslation();
  const [statistics, setStatistics] = useState<StatisticsData | null>(null);
  const [failed, setFailed] = useState(false);
  useEffect(() => {
    let active = true;
    setFailed(false);
    const params = from && to ? { from, to } : undefined;
    Promise.all([
      http.get<DailyPageViews>('/api/console/statistics/pv', { params }),
      http.get<Counts>('/api/console/statistics/os', { params }),
      http.get<Counts>('/api/console/statistics/browser', { params }),
    ]).then(([pv, os, browser]) => {
      if (active) {
        setStatistics({ pv: pv.data, os: os.data, browser: browser.data });
      }
    }).catch(() => {
      if (active) {
        setFailed(true);
      }
    });
    return () => {
      active = false;
    };
  }, [from, to]);

  const error = failed && <Alert showIcon type="error" message={t('workplace.statisticsLoadError')}
                                 description={statistics && t('workplace.statisticsShowingPrevious')}/>;
  const count = t('workplace.count');
  return <>
    {error}
    {!statistics && !failed && <Spin/>}
    {statistics && (Object.keys(statistics.pv).length ? <>
      <PageViewStatistics data={statistics.pv} onRestore={onRestore}/>
      <FieldStatistics name={{ x: t('workplace.operatingSystem'), y: count, series: count }} data={statistics.os}
                       onRestore={onRestore}/>
      <FieldStatistics name={{ x: t('workplace.browser'), y: count, series: count }} data={statistics.browser}
                       onRestore={onRestore}/>
    </> : <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={t('workplace.statisticsEmpty')}/>)}
  </>;
}

export default function Statistics({ loading }: { loading?: boolean }) {
  const t = useSiteTranslation();
  const [range, setRange] = useState<DateRange | null>(() => recentRange(1, 'months'));
  const [pickerOpen, setPickerOpen] = useState(false);
  const [from, to] = range?.map(date => date.format(DATE_FORMAT)) ?? [];
  const restoreRange = useCallback(() => {
    setRange(recentRange(1, 'months'));
    setPickerOpen(false);
  }, []);

  return <Card
    className={styles.statistics}
    style={{ marginBottom: 24 }}
    title={t('workplace.analytics')}
    bordered={false}
    loading={loading}
    bodyStyle={{ padding: 0 }}
    extra={
      <DatePicker.RangePicker
        className={styles.range}
        value={range}
        open={pickerOpen}
        onOpenChange={setPickerOpen}
        format={DATE_FORMAT}
        allowClear={false}
        placeholder={range ? [t('workplace.startDate'), t('workplace.endDate')] : [t('workplace.allDates'), '']}
        ranges={{
          [t('workplace.lastWeek')]: () => recentRange(1, 'weeks'),
          [t('workplace.lastTwoWeeks')]: () => recentRange(2, 'weeks'),
          [t('workplace.lastMonth')]: () => recentRange(1, 'months'),
          [t('workplace.lastTwoMonths')]: () => recentRange(2, 'months'),
          [t('workplace.lastYear')]: () => recentRange(1, 'years'),
          [t('workplace.lastTwoYears')]: () => recentRange(2, 'years'),
        }}
        renderExtraFooter={() => (
          <Button type="link" size="small" onClick={() => {
            setRange(null);
            setPickerOpen(false);
          }}>
            {t('workplace.allDates')}
          </Button>
        )}
        onChange={dates => {
          if (dates?.[0] && dates[1]) {
            setRange([dates[0], dates[1]]);
          }
        }}
      />
    }
  >
    <VisitMap from={from} to={to}/>
    <StatisticsCharts from={from} to={to} onRestore={restoreRange}/>
  </Card>;
}
