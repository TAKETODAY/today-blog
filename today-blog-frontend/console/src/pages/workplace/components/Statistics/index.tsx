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

import React, { useEffect, useState } from 'react';
import { Alert, Card, DatePicker, Empty, Spin } from 'antd';
import moment from 'moment';
import FieldStatistics from '../FieldStatistics';
import PageViewStatistics from '../PageViewStatistics';
import { http } from '@/utils/http';
import { useSiteTranslation } from '@/utils/use-site-translation';

const DATE_FORMAT = 'YYYY-MM-DD';

type DateRange = [moment.Moment, moment.Moment];
type Counts = Record<string, number>;
type DailyPageViews = import('../PageViewStatistics').DailyPageViews;
type LoadState = { pv: DailyPageViews; os: Counts; browser: Counts } | 'error' | null;

function recentRange(amount: number, unit: 'weeks' | 'months' | 'years'): DateRange {
  const end = moment().startOf('day');
  return [end.clone().subtract(amount, unit).add(1, 'day'), end];
}

function StatisticsCharts({ from, to }: { from: string; to: string }) {
  const t = useSiteTranslation();
  const [statistics, setStatistics] = useState<LoadState>(null);
  useEffect(() => {
    let active = true;
    const params = { from, to };
    Promise.all([
      http.get<DailyPageViews>('/api/statistics/pv', { params }),
      http.get<Counts>('/api/statistics/os', { params }),
      http.get<Counts>('/api/statistics/browser', { params }),
    ]).then(([pv, os, browser]) => {
      if (active) {
        setStatistics({ pv: pv.data, os: os.data, browser: browser.data });
      }
    }).catch(() => {
      if (active) {
        setStatistics('error');
      }
    });
    return () => {
      active = false;
    };
  }, [from, to]);

  if (statistics === null) {
    return <Spin/>;
  }
  if (statistics === 'error') {
    return <Alert showIcon type="error" message={t('workplace.statisticsLoadError')}/>;
  }
  if (!Object.keys(statistics.pv).length) {
    return <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={t('workplace.statisticsEmpty')}/>;
  }

  const count = t('workplace.count');
  return <>
    <PageViewStatistics data={statistics.pv}/>
    <FieldStatistics name={{ x: t('workplace.operatingSystem'), y: count, series: count }} data={statistics.os}/>
    <FieldStatistics name={{ x: t('workplace.browser'), y: count, series: count }} data={statistics.browser}/>
  </>;
}

export default function Statistics({ loading }: { loading?: boolean }) {
  const t = useSiteTranslation();
  const [range, setRange] = useState<DateRange>(() => recentRange(1, 'months'));
  const [from, to] = range.map(date => date.format(DATE_FORMAT));

  return <Card
    style={{ marginBottom: 24 }}
    title={t('workplace.analytics')}
    bordered={false}
    loading={loading}
    bodyStyle={{ padding: 0 }}
    extra={
      <DatePicker.RangePicker
        style={{ maxWidth: '52vw' }}
        value={range}
        format={DATE_FORMAT}
        allowClear={false}
        placeholder={[t('workplace.startDate'), t('workplace.endDate')]}
        ranges={{
          [t('workplace.lastWeek')]: () => recentRange(1, 'weeks'),
          [t('workplace.lastTwoWeeks')]: () => recentRange(2, 'weeks'),
          [t('workplace.lastMonth')]: () => recentRange(1, 'months'),
          [t('workplace.lastYear')]: () => recentRange(1, 'years'),
        }}
        onChange={dates => {
          if (dates?.[0] && dates[1]) {
            setRange([dates[0], dates[1]]);
          }
        }}
      />
    }
  >
    <StatisticsCharts key={`${from}/${to}`} from={from} to={to}/>
  </Card>;
}
