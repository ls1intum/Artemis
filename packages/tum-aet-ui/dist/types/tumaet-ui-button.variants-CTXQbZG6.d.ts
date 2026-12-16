type TumAetUiButtonSeverity = 'primary' | 'secondary' | 'success' | 'info' | 'warn' | 'danger' | 'contrast';
type TumAetUiButtonSize = 'small' | 'default' | 'large';
type TumAetUiButtonVariant = 'solid' | 'outlined' | 'text';
interface TumAetUiButtonVariantOptions {
  severity: TumAetUiButtonSeverity;
  size: TumAetUiButtonSize;
  variant: TumAetUiButtonVariant;
}
declare function tumAetUiButtonClasses(options: TumAetUiButtonVariantOptions): string;
export { tumAetUiButtonClasses as a, TumAetUiButtonVariantOptions as i, TumAetUiButtonSize as n, TumAetUiButtonVariant as r, TumAetUiButtonSeverity as t };