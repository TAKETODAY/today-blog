export type SettingValueType = 'bool' | 'string' | 'number';

export interface SettingGroup {
  group: string;
  count: number;
  name?: string;
  description?: string;
}

// 配置项数据结构
export interface SettingItem {
  name: string;
  value: string;
  valueType: SettingValueType;
  description: string | null;
  open: boolean;
  updateAt?: Date;
}
