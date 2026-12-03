// Register this callback using the documented mechanism of your installation.
// Both arguments are values supplied by the host, never fragments of JavaScript.
function receiveAnalyticsPayload(payload, trustedOptions) {
  if (typeof payload !== 'string' || payload.length > 16 * 1024 * 1024) {
    throw new Error('Некорректный размер пакета');
  }
  return window.NSDAnalytics.open(JSON.parse(payload), trustedOptions);
}

// Register one trusted transport in the same window that hosts the list action.
function registerAnalyticsTableSource(requestPage, trustedOptions = {}) {
  if (typeof requestPage !== 'function') {
    throw new Error('Укажите функцию запроса страниц аналитики');
  }
  window.openNsdAnalyticsList = async function (scope, title) {
    if (typeof scope !== 'string' || !scope.trim() || scope.length > 2048) {
      throw new Error('Некорректный контекст аналитики списка');
    }
    return window.NSDAnalytics.openTable(
      ({cursor, signal}) => requestPage({scope, cursor, signal}),
      title == null ? trustedOptions : {...trustedOptions, title}
    );
  };
}
