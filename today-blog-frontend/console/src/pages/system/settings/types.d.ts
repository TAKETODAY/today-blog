export type SettingValueType = 'bool' | 'string' | 'number' | 'enum';

export interface SettingGroup {
  id: string;
  count: number;
  name?: string;
  description?: string;
}

export interface SettingEnumOption {
  name: string;
  value: string;
  label: string;
  description: string;
}

// 配置项数据结构
export interface SettingItem {
  secret?: boolean;
  configured?: boolean;
  name: string;
  readonly label?: string;
  value: string | null;
  readonly hasDefault?: boolean;
  readonly defaultValue?: string | null;
  valueType: SettingValueType;
  readonly allowedValues?: readonly string[];
  readonly enumType?: string;
  readonly enumOptions?: readonly SettingEnumOption[];
  description: string | null;
  open: boolean;
}
