export type SettingValueType = 'bool' | 'string' | 'number' | 'list' | 'map' | 'enum';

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
  readonly id: string;
  readonly name?: string;
  value?: string | null;

  secret?: boolean;
  configured?: boolean;
  readonly allowNull?: boolean;
  readonly hasDefault?: boolean;
  readonly defaultValue?: string | null;
  valueType: SettingValueType;
  readonly allowedValues?: readonly string[];
  readonly enumType?: string;
  readonly enumOptions?: readonly SettingEnumOption[];
  description: string | null;
  open: boolean;
}
