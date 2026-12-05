/* Print button on the ticket page. Kept in a file because the Content-Security-Policy forbids
   inline event handlers. */
(function () {
    'use strict';
    var button = document.getElementById('print');
    if (button) {
        button.addEventListener('click', function () { window.print(); });
    }
})();
