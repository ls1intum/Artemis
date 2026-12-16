import "@angular/core";
import "@angular/cdk/overlay";
type TumAetUiOverlayPlacement = 'top' | 'bottom' | 'left' | 'right';
/**
 * How a panel above or below its origin lines up with it: centred, or with its start or end edge on the origin's.
 * A panel beside its origin (`left`, `right`) is always centred.
 */
type TumAetUiOverlayAlignment = 'center' | 'start' | 'end';
export { TumAetUiOverlayPlacement as n, TumAetUiOverlayAlignment as t };