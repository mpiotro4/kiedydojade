package pl.kiedydojade.domain.forecast;

/**
 * How far the real arrival fell from the model's forecast when the forecast was made {@code leadMin} minutes ahead,
 * measured by the backtest: the 10th and 90th percentile of (actual - forecast), in minutes. {@code lowMin} is
 * usually negative (the bus came earlier), {@code highMin} positive (it came later).
 */
public record ErrorBand(double leadMin, double lowMin, double highMin) {}
