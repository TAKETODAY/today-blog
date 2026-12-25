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

import React from 'react';
import ReactEcharts from 'echarts-for-react';
import { useSiteTranslation } from '@/utils/use-site-translation';

export type DailyPageViews = Record<string, { pv: number; ip: number }>;

export default function PageViewStatistics({ data, onRestore }: { data: DailyPageViews; onRestore: () => void }) {
  const t = useSiteTranslation();
  const dates = Object.keys(data).sort();
  const option = {
    tooltip: {
      trigger: 'axis',
      axisPointer: {
        type: 'cross',
        label: { backgroundColor: '#283b56' },
      },
    },
    legend: { data: ['PV', 'IP'] },
    toolbox: {
      show: true,
      feature: { dataView: { readOnly: false }, restore: {}, saveAsImage: {} },
    },
    dataZoom: [{}, { type: 'inside' }],
    xAxis: {
      type: 'category',
      data: dates,
      name: t('workplace.date'),
    },
    yAxis: { type: 'value', name: t('workplace.count') },
    series: [
      { name: 'PV', type: 'line', data: dates.map(date => data[date].pv) },
      { name: 'IP', type: 'line', data: dates.map(date => data[date].ip) },
    ],
  };

  // Keep the built-in restore action based on the currently displayed data during a reload.
  return <ReactEcharts option={option} notMerge onEvents={{ restore: onRestore }} style={{ height: 400 }}/>;
}
