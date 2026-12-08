import React, { act } from 'react';
import { createRoot } from 'react-dom/client';
import moment from 'moment';
import Statistics from '@/pages/workplace/components/Statistics';
import { http } from '@/utils/http';

jest.mock('@/utils/http', () => ({ http: { get: jest.fn() } }));
jest.mock('@umijs/max', () => ({ useIntl: require('../../site-intl').getTestIntl }));
jest.mock('echarts-for-react', () => ({
  __esModule: true,
  default: ({ option }) => <pre>{JSON.stringify(option.series)}</pre>,
}));
jest.mock('antd', () => ({
  ...jest.requireActual('antd'),
  DatePicker: {
    RangePicker: ({ ranges, onChange, renderExtraFooter }) => <>
      {Object.entries(ranges).map(([label, range]: [string, any]) => (
        <button key={label} onClick={() => onChange(range())}>{label}</button>
      ))}
      {renderExtraFooter?.()}
    </>,
  },
}));

describe('Statistics', () => {
  const get = http.get as jest.Mock;
  const previous = globalThis.IS_REACT_ACT_ENVIRONMENT;
  let container: HTMLDivElement;
  let root = createRoot(document.createElement('div'));

  beforeEach(() => {
    globalThis.IS_REACT_ACT_ENVIRONMENT = true;
    get.mockReset();
    container = document.createElement('div');
    document.body.appendChild(container);
    root = createRoot(container);
  });

  afterEach(() => {
    act(() => root.unmount());
    container.remove();
    globalThis.IS_REACT_ACT_ENVIRONMENT = previous;
  });

  it('offers two-month, two-year and all-time ranges for every chart', async () => {
    get.mockResolvedValue({ data: {} });
    await act(async () => {
      root.render(<Statistics/>);
    });
    const today = moment().startOf('day');
    const twoMonthsAgo = today.clone().subtract(2, 'months').add(1, 'day');
    const twoYearsAgo = today.clone().subtract(2, 'years').add(1, 'day');
    const paths = ['/api/statistics/pv', '/api/statistics/os', '/api/statistics/browser'];

    for (const [label, start] of [
      ['最近两个月', twoMonthsAgo],
      ['最近两年', twoYearsAgo],
      ['全部', null],
    ] as const) {
      get.mockClear();
      const button = Array.from(container.querySelectorAll('button')).find(item => item.textContent === label);
      expect(button).toBeDefined();
      await act(async () => {
        button?.click();
      });
      const params = start ? { from: start.format('YYYY-MM-DD'), to: today.format('YYYY-MM-DD') } : undefined;
      expect(get.mock.calls).toEqual(paths.map(path => [path, { params }]));
    }
  });

  it('keeps the existing charts mounted until the selected range has loaded', async () => {
    const today = moment().format('YYYY-MM-DD');
    get.mockResolvedValueOnce({ data: { [today]: { pv: 8, ip: 4 } } })
      .mockResolvedValueOnce({ data: { macOS: 8 } })
      .mockResolvedValueOnce({ data: { Chrome: 8 } });
    await act(async () => {
      root.render(<Statistics/>);
    });
    const charts = Array.from(container.querySelectorAll('pre'));
    expect(charts).toHaveLength(3);

    const responses: Array<(value: unknown) => void> = [];
    get.mockImplementation(() => new Promise(resolve => responses.push(resolve)));
    await act(async () => {
      Array.from(container.querySelectorAll('button')).find(button => button.textContent === '最近一周')?.click();
    });

    expect(responses).toHaveLength(3);
    expect(container.querySelectorAll('pre')).toHaveLength(3);
    expect(container.querySelector('pre')).toBe(charts[0]);

    await act(async () => {
      responses[0]({ data: { [today]: { pv: 12, ip: 6 } } });
      responses[1]({ data: { macOS: 12 } });
      responses[2]({ data: { Chrome: 12 } });
    });
    expect(container.querySelector('pre')).toBe(charts[0]);
    expect(charts[0].textContent).toContain('"data":[12]');
  });

  it('loads the same date range for all three charts and ignores the old response', async () => {
    const oldResponses: Array<(value: unknown) => void> = [];
    get.mockImplementationOnce(() => new Promise(resolve => oldResponses.push(resolve)))
      .mockImplementationOnce(() => new Promise(resolve => oldResponses.push(resolve)))
      .mockImplementationOnce(() => new Promise(resolve => oldResponses.push(resolve)));
    const today = moment().format('YYYY-MM-DD');
    const month = moment().subtract(1, 'month').add(1, 'day').format('YYYY-MM-DD');
    const week = moment().subtract(6, 'days').format('YYYY-MM-DD');

    await act(async () => {
      root.render(<Statistics/>);
    });

    const paths = ['/api/statistics/pv', '/api/statistics/os', '/api/statistics/browser'];
    expect(get.mock.calls).toEqual(paths.map(path => [path, { params: { from: month, to: today } }]));
    get.mockResolvedValueOnce({ data: { [today]: { pv: 8, ip: 4 } } })
      .mockResolvedValueOnce({ data: { macOS: 8 } })
      .mockResolvedValueOnce({ data: { Chrome: 8 } });

    await act(async () => {
      Array.from(container.querySelectorAll('button')).find(button => button.textContent === '最近一周')?.click();
    });

    expect(get.mock.calls.slice(3)).toEqual(paths.map(path => [path, { params: { from: week, to: today } }]));
    const chart = container.querySelector('pre');
    expect(JSON.parse(chart!.textContent!)).toEqual([
      { name: 'PV', type: 'line', data: [8] },
      { name: 'IP', type: 'line', data: [4] },
    ]);
    await act(async () => {
      oldResponses.forEach(resolve => resolve({ data: {} }));
    });
    expect(container.querySelector('pre')?.textContent).toBe(chart?.textContent);
  });
});
