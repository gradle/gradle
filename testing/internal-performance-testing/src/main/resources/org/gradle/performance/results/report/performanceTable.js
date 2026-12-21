document.addEventListener('DOMContentLoaded', () => {
    // Tag each cell with the column group of its header, e.g. "details"
    for (const table of document.querySelectorAll('table')) {
        if (!table.querySelector('tr.control-groups')) {
            continue;
        }
        let slices = [];
        for (const row of table.querySelectorAll('tr')) {
            if (row.classList.contains('control-groups')) {
                slices = [];
                for (const header of row.querySelectorAll('th')) {
                    const title = header.textContent.trim();
                    const id = title.replace(/[^\w]/g, '-').toLowerCase();
                    if (title.length > 0) {
                        header.classList.add(id);
                    }
                    for (let i = 0; i < parseInt(header.getAttribute('colspan')); i++) {
                        slices.push(title.length > 0 ? id : undefined);
                    }
                }
            } else {
                row.querySelectorAll('td,th').forEach((cell, index) => {
                    if (slices[index]) {
                        cell.classList.add(slices[index]);
                    }
                });
            }
        }
    }

    // Stripe table rows, restarting after each header row
    for (const table of document.querySelectorAll('table')) {
        const rows = table.querySelectorAll('tr');
        if (rows.length === 1) {
            continue;
        }
        let counter = 0;
        for (const row of rows) {
            if (row.querySelector(':scope > th')) {
                counter = 0;
                continue;
            }
            if (counter % 2 === 0) {
                row.classList.add('table-row-even');
            }
            counter++;
        }
    }
});
