export type SettingValueType = 'bool' | 'string' | 'number' | 'enum';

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
  readonly allowedValues?: readonly string[];
  description: string | null;
  open: boolean;
  updateAt?: Date;
}
