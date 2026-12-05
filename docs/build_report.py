"""
Builds the UCS553 mini project report (.docx) in the department's prescribed format.

Usage:
    E:\\tools\\docx-venv\\Scripts\\python.exe docs\\build_report.py

Output: docs/SeatSync_Project_Report.docx
"""
from pathlib import Path

from docx import Document
from docx.enum.section import WD_SECTION
from docx.enum.table import WD_TABLE_ALIGNMENT
from docx.enum.text import WD_ALIGN_PARAGRAPH, WD_BREAK
from docx.oxml import OxmlElement
from docx.oxml.ns import qn
from docx.shared import Inches, Pt, RGBColor

DOCS = Path(__file__).resolve().parent
SHOTS = DOCS / "screenshots"
OUT = DOCS / "SeatSync_Project_Report.docx"

BODY_FONT = "Times New Roman"
MONO_FONT = "Consolas"
ACCENT = RGBColor(0x8F, 0x26, 0x12)   # the app's stamp red, darkened for print
MUTED = RGBColor(0x44, 0x44, 0x44)


# --------------------------------------------------------------------------- helpers

def set_cell_shading(cell, hex_fill):
    shd = OxmlElement("w:shd")
    shd.set(qn("w:val"), "clear")
    shd.set(qn("w:color"), "auto")
    shd.set(qn("w:fill"), hex_fill)
    cell._tc.get_or_add_tcPr().append(shd)


def keep_rows_together(table):
    """Stop a row splitting across a page break, which otherwise leaves an orphaned cell
    fragment at the top of the next page."""
    for row in table.rows:
        tr_pr = row._tr.get_or_add_trPr()
        cant_split = OxmlElement("w:cantSplit")
        tr_pr.append(cant_split)


def set_cell_borders(cell, color="BFBFBF", sz="6"):
    borders = OxmlElement("w:tcBorders")
    for edge in ("top", "left", "bottom", "right"):
        el = OxmlElement(f"w:{edge}")
        el.set(qn("w:val"), "single")
        el.set(qn("w:sz"), sz)
        el.set(qn("w:space"), "0")
        el.set(qn("w:color"), color)
        borders.append(el)
    cell._tc.get_or_add_tcPr().append(borders)


def remove_page_borders(section):
    """A new section inherits the previous sectPr, so the cover border must be stripped."""
    sect_pr = section._sectPr
    for borders in sect_pr.findall(qn("w:pgBorders")):
        sect_pr.remove(borders)


def add_page_borders(section):
    """Decorative single-line border around the cover page, as in the template."""
    sect_pr = section._sectPr
    borders = OxmlElement("w:pgBorders")
    borders.set(qn("w:offsetFrom"), "page")
    for edge in ("top", "left", "bottom", "right"):
        el = OxmlElement(f"w:{edge}")
        el.set(qn("w:val"), "single")
        el.set(qn("w:sz"), "8")
        el.set(qn("w:space"), "24")
        el.set(qn("w:color"), "000000")
        borders.append(el)
    sect_pr.append(borders)


def add_page_number_footer(section):
    footer = section.footer
    p = footer.paragraphs[0]
    p.alignment = WD_ALIGN_PARAGRAPH.CENTER
    run = p.add_run()
    fld = OxmlElement("w:fldSimple")
    fld.set(qn("w:instr"), "PAGE")
    run._r.addnext(fld)
    for r in p.runs:
        r.font.name = BODY_FONT
        r.font.size = Pt(10)


def para(doc, text="", size=12, bold=False, italic=False, align=None, space_after=6,
         space_before=0, font=BODY_FONT, color=None, line_spacing=1.15):
    p = doc.add_paragraph()
    if align is not None:
        p.alignment = align
    pf = p.paragraph_format
    pf.space_after = Pt(space_after)
    pf.space_before = Pt(space_before)
    pf.line_spacing = line_spacing
    if bold and size >= 12.5:
        pf.keep_with_next = True   # a sub-heading must never sit alone at the foot of a page
    if text:
        run = p.add_run(text)
        run.font.name = font
        run.font.size = Pt(size)
        run.bold = bold
        run.italic = italic
        if color is not None:
            run.font.color.rgb = color
        run._element.rPr.rFonts.set(qn("w:eastAsia"), font)
    return p


def body(doc, text, justify=True):
    return para(doc, text, size=12, space_after=8,
                align=WD_ALIGN_PARAGRAPH.JUSTIFY if justify else None)


def bullet(doc, text, level=0, size=12):
    p = doc.add_paragraph(style="List Bullet" if level == 0 else "List Bullet 2")
    p.paragraph_format.space_after = Pt(4)
    p.paragraph_format.line_spacing = 1.12
    run = p.add_run(text)
    run.font.name = BODY_FONT
    run.font.size = Pt(size)
    return p


def heading(doc, text, level, page_break_before=False):
    h = doc.add_heading(text, level=level)
    h.paragraph_format.page_break_before = page_break_before
    h.paragraph_format.space_before = Pt(18 if level == 1 else 12)
    h.paragraph_format.space_after = Pt(8)
    h.paragraph_format.keep_with_next = True
    for run in h.runs:
        run.font.name = BODY_FONT
        run.font.color.rgb = ACCENT if level == 1 else RGBColor(0x1F, 0x1F, 0x1F)
        run.font.size = Pt(17 if level == 1 else 13.5)
        run.bold = True
        run._element.rPr.rFonts.set(qn("w:eastAsia"), BODY_FONT)
    return h


def code_block(doc, code, caption=None):
    """Monospaced, shaded, single-cell table — keeps code visually separate from prose."""
    table = doc.add_table(rows=1, cols=1)
    table.alignment = WD_TABLE_ALIGNMENT.CENTER
    cell = table.cell(0, 0)
    set_cell_shading(cell, "F7F3EA")
    set_cell_borders(cell, "CFC6B4")
    cell.paragraphs[0]._element.getparent().remove(cell.paragraphs[0]._element)
    for line in code.strip("\n").split("\n"):
        p = cell.add_paragraph()
        p.paragraph_format.space_after = Pt(0)
        p.paragraph_format.space_before = Pt(0)
        p.paragraph_format.line_spacing = 1.0
        run = p.add_run(line if line else " ")
        run.font.name = MONO_FONT
        run.font.size = Pt(8.5)
        run._element.rPr.rFonts.set(qn("w:eastAsia"), MONO_FONT)
    keep_rows_together(table)   # a listing should never be torn across a page break
    if caption:
        para(doc, caption, size=9.5, italic=True, align=WD_ALIGN_PARAGRAPH.CENTER,
             space_before=3, space_after=10, color=MUTED)
    else:
        para(doc, "", size=6, space_after=0)
    return table


def data_table(doc, headers, rows, widths=None, caption=None, font_size=10):
    table = doc.add_table(rows=1, cols=len(headers))
    table.style = "Table Grid"
    table.alignment = WD_TABLE_ALIGNMENT.CENTER
    hdr = table.rows[0]
    for i, text in enumerate(headers):
        cell = hdr.cells[i]
        set_cell_shading(cell, "EFE9DC")
        p = cell.paragraphs[0]
        p.paragraph_format.space_after = Pt(2)
        p.paragraph_format.space_before = Pt(2)
        run = p.add_run(text)
        run.bold = True
        run.font.name = BODY_FONT
        run.font.size = Pt(font_size)
    for row in rows:
        cells = table.add_row().cells
        for i, text in enumerate(row):
            p = cells[i].paragraphs[0]
            p.paragraph_format.space_after = Pt(2)
            p.paragraph_format.space_before = Pt(2)
            # A leading backtick marks the whole cell as code. Strip every backtick, not just
            # the outer pair, so a cell with inline code never leaks the marker into the page.
            mono = text.startswith("`")
            run = p.add_run(text.replace("`", ""))
            run.font.name = MONO_FONT if mono else BODY_FONT
            run.font.size = Pt(font_size - 0.5 if mono else font_size)
    if widths:
        for row in table.rows:
            for i, w in enumerate(widths):
                row.cells[i].width = Inches(w)
    keep_rows_together(table)
    if caption:
        para(doc, caption, size=9.5, italic=True, align=WD_ALIGN_PARAGRAPH.CENTER,
             space_before=4, space_after=10, color=MUTED)
    else:
        para(doc, "", size=6, space_after=0)
    return table


def figure(doc, filename, caption, width=6.3):
    path = SHOTS / filename
    if not path.exists():
        raise FileNotFoundError(path)
    p = doc.add_paragraph()
    p.alignment = WD_ALIGN_PARAGRAPH.CENTER
    p.paragraph_format.space_before = Pt(8)
    p.paragraph_format.space_after = Pt(3)
    p.add_run().add_picture(str(path), width=Inches(width))
    para(doc, caption, size=10, italic=True, align=WD_ALIGN_PARAGRAPH.CENTER,
         space_after=14, color=MUTED)


def add_toc_field(doc):
    p = doc.add_paragraph()
    run = p.add_run()
    fld_begin = OxmlElement("w:fldChar")
    fld_begin.set(qn("w:fldCharType"), "begin")
    fld_begin.set(qn("w:dirty"), "true")
    instr = OxmlElement("w:instrText")
    instr.set(qn("xml:space"), "preserve")
    instr.text = r'TOC \o "1-2" \h \z \u'
    fld_sep = OxmlElement("w:fldChar")
    fld_sep.set(qn("w:fldCharType"), "separate")
    placeholder = OxmlElement("w:t")
    placeholder.text = "Right-click here and choose \u201cUpdate Field\u201d to build the table of contents."
    fld_end = OxmlElement("w:fldChar")
    fld_end.set(qn("w:fldCharType"), "end")
    for el in (fld_begin, instr, fld_sep, placeholder, fld_end):
        run._r.append(el)
    run.font.name = BODY_FONT
    run.font.size = Pt(11)


# --------------------------------------------------------------------------- document

doc = Document()

# base styles
normal = doc.styles["Normal"]
normal.font.name = BODY_FONT
normal.font.size = Pt(12)
normal.element.rPr.rFonts.set(qn("w:eastAsia"), BODY_FONT)

for name, size in (("Heading 1", 17), ("Heading 2", 13.5), ("Heading 3", 12.5)):
    st = doc.styles[name]
    st.font.name = BODY_FONT
    st.font.size = Pt(size)
    st.font.bold = True
    st.element.rPr.rFonts.set(qn("w:eastAsia"), BODY_FONT)

section = doc.sections[0]
section.page_width = Inches(8.5)
section.page_height = Inches(11)
section.top_margin = Inches(1)
section.bottom_margin = Inches(1)
section.left_margin = Inches(1.1)
section.right_margin = Inches(0.9)
add_page_borders(section)

# ============================================================== 1. COVER PAGE
para(doc, "UCS553: Enterprise Web Application", size=22, bold=True,
     align=WD_ALIGN_PARAGRAPH.CENTER, space_before=6, space_after=2)
para(doc, "Mini Project Report", size=22, bold=True,
     align=WD_ALIGN_PARAGRAPH.CENTER, space_after=14)

para(doc, "SeatSync", size=21, bold=True, align=WD_ALIGN_PARAGRAPH.CENTER,
     space_after=2, color=ACCENT)
para(doc, "High-Concurrency Event Ticketing and", size=16, bold=True,
     align=WD_ALIGN_PARAGRAPH.CENTER, space_after=0)
para(doc, "Conflict-Free Reservation Engine", size=16, bold=True,
     align=WD_ALIGN_PARAGRAPH.CENTER, space_after=14)

para(doc, "Under the Guidance of", size=14, align=WD_ALIGN_PARAGRAPH.CENTER, space_after=4)
para(doc, "Ms. Deepti Gupta", size=14, bold=True, align=WD_ALIGN_PARAGRAPH.CENTER, space_after=0)
para(doc, "Thapar Institute of Engineering Technology", size=14,
     align=WD_ALIGN_PARAGRAPH.CENTER, space_after=10)

logo = doc.add_paragraph()
logo.alignment = WD_ALIGN_PARAGRAPH.CENTER
logo.paragraph_format.space_after = Pt(10)
logo.add_run().add_picture(str(DOCS / "tiet-logo.jpeg"), width=Inches(1.3))

para(doc, "Submitted By :", size=14, bold=True, space_after=4)
for line in ("1024030358\tGavisht Singh", "1024030355\tKartikeya Khullar", "1024030354\tNishant Bimra"):
    member = para(doc, line, size=14, space_after=2)
    member.paragraph_format.tab_stops.add_tab_stop(Inches(1.7))   # line the names up

para(doc, "Computer Science Engineering Department", size=13, bold=True,
     align=WD_ALIGN_PARAGRAPH.CENTER, space_before=14, space_after=0)
para(doc, "Thapar Institute of Engineering Technology, Patiala", size=13, bold=True,
     align=WD_ALIGN_PARAGRAPH.CENTER, space_after=12)

para(doc, "In Partial Fulfilment of the Requirements for the Degree of",
     size=12, align=WD_ALIGN_PARAGRAPH.CENTER, space_after=0)
para(doc, "Bachelor of Engineering in Computer Engineering",
     size=12, align=WD_ALIGN_PARAGRAPH.CENTER, space_after=0)
para(doc, "at", size=12, align=WD_ALIGN_PARAGRAPH.CENTER, space_after=0)
para(doc, "Thapar Institute of Engineering Technology, Patiala",
     size=12, align=WD_ALIGN_PARAGRAPH.CENTER, space_after=10)
para(doc, "November 2026", size=12, bold=True, align=WD_ALIGN_PARAGRAPH.CENTER,
     space_after=0)

# A fresh section so the page border stays on the cover page only.
body_section = doc.add_section(WD_SECTION.NEW_PAGE)
body_section.page_width = Inches(8.5)
body_section.page_height = Inches(11)
body_section.top_margin = Inches(1)
body_section.bottom_margin = Inches(1)
body_section.left_margin = Inches(1.1)
body_section.right_margin = Inches(0.9)
remove_page_borders(body_section)
body_section.footer.is_linked_to_previous = False
add_page_number_footer(body_section)

VERIFY_LISTING = """
[INFO] Tests run:  9, Failures: 0, Errors: 0, Skipped: 0 -- Code39Test
[INFO] Tests run:  4, Failures: 0, Errors: 0, Skipped: 0 -- DatabaseScriptTest
[INFO] Tests run:  3, Failures: 0, Errors: 0, Skipped: 0 -- DataSeederTest
[INFO] Tests run: 13, Failures: 0, Errors: 0, Skipped: 0 -- SeatLockManagerTest
[INFO] Tests run:  4, Failures: 0, Errors: 0, Skipped: 0 -- BookingServiceTest
[INFO] Tests run:  5, Failures: 0, Errors: 0, Skipped: 0 -- ReservationServiceTest
[INFO] Tests run:  4, Failures: 0, Errors: 0, Skipped: 0 -- SeatMapBroadcasterTest
[INFO] Tests run:  4, Failures: 0, Errors: 0, Skipped: 0 -- SimulatedPaymentGatewayTest
[INFO] Tests run: 15, Failures: 0, Errors: 0, Skipped: 0 -- SeatApiControllerTest
[INFO] Tests run: 61, Failures: 0, Errors: 0, Skipped: 0
[INFO] --- failsafe:3.2.5:integration-test ---
[INFO] Tests run:  7, Failures: 0, Errors: 0, Skipped: 0 -- ConcurrentBookingIT
[INFO] Tests run:  7, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
"""

# ============================================================== 2. ABSTRACT
heading(doc, "Abstract", 1)
body(doc,
     "SeatSync is a Java enterprise web application that sells reserved seats for live events to "
     "many customers at once without ever selling the same seat twice, and without ever taking "
     "money from a customer for a seat they do not receive. The problem is specific and well known "
     "in ticketing: when a popular show goes on sale, thousands of people pick the same few seats "
     "in the same few seconds. A system that protects itself by locking database rows for the "
     "whole checkout stays correct but stops responding, because every slow or abandoned checkout "
     "holds a database connection, and the pool runs out long before the seats do.")
body(doc,
     "The engine splits a booking into three stages, each guarded by a different mechanism. Stage "
     "one places an all-or-nothing, ten-minute lock on the chosen seats in an in-memory lock table "
     "that is never written to the database, and only then re-reads the seats to confirm they are "
     "unsold, which closes the gap a check-then-lock design leaves open. Stage two charges the card "
     "outside any database transaction. Stage three runs one short transaction that re-verifies "
     "every seat and writes the booking, tickets and payment together. JPA optimistic locking and a "
     "UNIQUE constraint on the ticket's seat column sit underneath as a database-level guarantee. "
     "Because a card charge and a database write can never share one atomic transaction, a commit "
     "that fails after the charge is undone by an automatic refund, a compensating action in the "
     "style of the saga pattern.")
body(doc,
     "Seat availability reaches every open browser through Server-Sent Events. Rather than telling "
     "each viewer to re-download the seat map, which would multiply load by the number of viewers "
     "in exactly the situation the system exists for, the server batches changes every 200 "
     "milliseconds and pushes only the seats that changed. The web layer is protected by Spring "
     "Security: a staff login for the back office, a CSRF token on every state-changing request, a "
     "strict Content-Security-Policy and per-client rate limiting. Each printed ticket carries a "
     "Code 39 barcode that was independently decoded by the ZXing library.")
body(doc,
     "The application uses Java 17, Spring Boot 3.3, Spring MVC, Spring Security, Spring Data JPA "
     "with Hibernate, Thymeleaf and an embedded H2 database in MySQL compatibility mode. Its demo "
     "line-up of concerts, conventions, comedy and food events spans venues from 72 to 704 seats. "
     "Sixty-eight automated tests pass, including a race in which two hundred threads compete for one "
     "seat. A separate live test released two hundred independent HTTP clients, each with its own "
     "session, within 4.08 milliseconds of each other at a single stadium seat on a running server: "
     "exactly one booking was created and no customer was charged without receiving a seat.")

# ============================================================== 3. TABLE OF CONTENTS
heading(doc, "Table of Contents", 1, page_break_before=True)
add_toc_field(doc)

# ============================================================== CHAPTER 1
heading(doc, "Chapter 1: Introduction", 1, page_break_before=True)

heading(doc, "1.1 Introduction to the Project", 2)
body(doc,
     "Online ticketing is one of the few consumer workloads where demand does not rise gradually; "
     "it arrives all at once. A concert goes on sale at a published minute, and traffic jumps from "
     "a trickle to tens of thousands of requests per minute, concentrated on one event and, within "
     "it, on the same handful of rows near the stage. The thing being sold cannot be divided or "
     "swapped: seat A1 is not interchangeable with A2 for the person who chose it, and it cannot "
     "be sold twice and sorted out later the way an overbooked flight sometimes is.")
body(doc,
     "SeatSync is a working Java web application that takes this problem seriously. A customer "
     "browses the line-up, opens a live seat map drawn as a curved auditorium, holds up to six "
     "seats for ten minutes, pays through a simulated card gateway, and receives a booking "
     "reference with one printable, barcoded ticket per seat. Staff sign in to a back office that "
     "shows the live lock table, seat inventory and recent bookings.")
body(doc,
     "The project was built for UCS553 Enterprise Web Application. It uses the layered "
     "architecture, dependency injection, declarative transactions, object-relational mapping, "
     "server-side templating and framework-level security that the course covers, organised "
     "around one engineering question: how does a Java application stay correct under contention "
     "without becoming slow?")

heading(doc, "1.2 Problem Statement", 2)
body(doc,
     "When several customers choose the same seat at the same moment, a naive booking system fails "
     "in one of two ways. If it checks availability and then writes the booking as two separate "
     "steps, two requests can both pass the check before either writes, and the seat is sold twice. "
     "If it instead guards the whole checkout with a database lock, it is correct but fragile: a "
     "customer who opens the payment page and walks away keeps a row locked and a connection "
     "checked out, and during a ticket drop the connection pool is exhausted within seconds, so the "
     "site stops responding for everyone.")
body(doc, "The system must therefore satisfy all of the following at once:")
for item in (
    "A seat must never be confirmed to more than one customer, under any interleaving of requests.",
    "No customer may be charged for a seat they do not receive. If a charge succeeds and the "
    "booking cannot be completed, the money must be returned and the customer told so truthfully.",
    "A customer who selects seats must get a fair, exclusive window in which to pay for them.",
    "An abandoned checkout must return its seats to sale automatically, without any database write.",
    "Slow payment processing must not hold database locks or connections.",
    "Everyone viewing an event must see availability change in near real time, without the update "
    "mechanism itself turning a busy event into a flood of full seat-map downloads.",
    "A partially available group booking must fail as a whole, not silently reserve a subset.",
    "Staff-only information, such as customer names and the live lock table, must not be visible "
    "to the public, and other websites must not be able to act on a customer's session.",
):
    bullet(doc, item)

heading(doc, "1.3 Objectives of the Project", 2)
for item in (
    "To build a conflict-free seat reservation engine in which exactly one of any number of "
    "competing customers can acquire a given seat.",
    "To implement a temporary, in-memory seat hold with a ten-minute lifetime that expires on its "
    "own, so abandoning a checkout performs no database writes.",
    "To take the lock before verifying availability, so that no customer can hold, and therefore "
    "pay for, a seat that was sold a moment earlier.",
    "To keep payment outside the database transaction and to compensate a failed commit with an "
    "automatic refund.",
    "To defend the core invariant at several layers: the in-memory lock, JPA optimistic locking "
    "and a database UNIQUE constraint.",
    "To push live availability to every viewer as small, coalesced deltas, so load grows with the "
    "number of changes rather than with the number of viewers.",
    "To secure the web layer with Spring Security: staff authentication, CSRF protection, a strict "
    "Content-Security-Policy, rate limiting and privacy-preserving pages.",
    "To issue printable tickets with standards-compliant, scannable Code 39 barcodes.",
    "To apply the Java Collections Framework, records, enumerations and java.util.concurrent to a "
    "realistic problem, and to prove every concurrency claim with automated tests.",
):
    bullet(doc, item)

heading(doc, "1.4 Scope of the Project", 2)
body(doc,
     "The project delivers a complete, runnable three-tier web application: a filterable line-up "
     "of seven demo events (three concerts, two convention events, a comedy show and a food event, "
     "from 72 to 704 seats, each with its own prices), a live curved seat map with three price "
     "tiers, the full hold, pay and commit flow with "
     "automatic refunds, printable barcoded tickets, a secured back office, per-client rate "
     "limiting, a uniform error contract across every endpoint, and the test suite and load-test "
     "program that verify the concurrency behaviour.")
body(doc,
     "Some things are deliberately out of scope. Payment uses a simulated gateway that checks the "
     "Luhn checksum, declines published test numbers and supports refunds; no real card data is "
     "accepted, and only the last four digits are stored. Customers do not create accounts; a hold "
     "is owned by the HTTP session. Customer-initiated cancellation is not implemented. The "
     "application runs as a single instance; a multi-server deployment would move the lock table "
     "to a shared store such as Redis, keeping the same flow and database constraints.")

# ============================================================== CHAPTER 2
heading(doc, "Chapter 2: System Design", 1, page_break_before=True)

heading(doc, "2.1 System Architecture", 2)
body(doc,
     "The application is layered, and each layer depends only on the one below it. The client tier "
     "is a set of server-rendered Thymeleaf pages; the seat map is drawn in SVG by a script that "
     "talks to a JSON API and listens on a Server-Sent Events stream. Every request first passes a "
     "per-IP rate limiter and then Spring Security, which checks CSRF tokens, adds security headers "
     "and guards the back office, before reaching the controllers. The service tier holds the "
     "reservation engine. The persistence tier is Spring Data JPA over Hibernate and an embedded H2 "
     "database in MySQL compatibility mode.")
figure(doc, "d1-architecture.jpg",
       "Figure 2.1  Layered architecture. Red marks the booking path and the components that "
       "enforce the no-double-booking guarantee.")
body(doc,
     "Three decisions in this diagram matter most. The lock table is not a database table: seat "
     "status AVAILABLE and BOOKED are persisted, but HELD exists only in memory, which is why an "
     "abandoned checkout costs nothing. The card charge, and any refund, sit outside the "
     "transactional boundary, so the commit transaction contains no network calls. And writers "
     "never talk to browsers directly: they mark which seats changed, and a separate publisher "
     "sends one combined update a few times a second.")

heading(doc, "2.2 Use Case Diagram", 2)
body(doc,
     "The customer is the primary actor. The payment gateway is a supporting actor that both "
     "authorises charges and processes refunds. The hold sweeper is a system actor because it "
     "releases abandoned holds without any person involved. Operations staff must sign in before "
     "they can monitor the system. Refunding a payment extends committing a booking: it happens "
     "only when the commit fails after the card has been charged.")
figure(doc, "d2-usecase.jpg", "Figure 2.2  Use case diagram.")

heading(doc, "2.3 Class Diagram", 2)
body(doc,
     "The domain model has five persistent entities and two enumerations. An Event owns many Seats; "
     "a Booking owns its Tickets by composition and has exactly one Payment; each Ticket admits one "
     "Seat, and the UNIQUE constraint on that link is the final guarantee against selling a seat "
     "twice. The reservation core is separate from the domain model. SeatLockManager holds the lock "
     "table, partitioned by event, and SeatHold is an immutable record describing one lock. "
     "PaymentGateway is an interface with charge and refund, so the booking flow can be tested "
     "without real input or output. BookingCommitService is a separate bean so that Spring's "
     "transaction proxy actually applies. SeatMapBroadcaster collects seat changes for the live "
     "updates, and Code39 turns ticket codes into barcodes.")
figure(doc, "d3-class.jpg", "Figure 2.3  Class diagram of the domain model and reservation core.")

heading(doc, "2.4 Activity Diagram", 2)
body(doc,
     "The activity diagram follows one booking from seat selection to tickets, with each stage in "
     "its own band and every failure path drawn. In stage one, a cheap check first turns away "
     "seats that are visibly sold; the seats are then claimed atomically, and only after the claim "
     "succeeds are they re-read, because that is the only moment the answer cannot change. A "
     "customer who loses a race, or whose card is declined, returns to a usable state; a declined "
     "customer keeps their hold and can retry. If stage three finds a seat already taken, the "
     "charge is refunded before the customer is told.")
figure(doc, "d4-activity.jpg", "Figure 2.4  Activity diagram of the three-stage booking flow.",
       width=5.3)

heading(doc, "2.5 Database Design / ER Diagram", 2)
body(doc,
     "Five tables hold committed state, defined in database/schema.sql (Section 3.7). Three constraints carry most of the safety guarantees: UNIQUE on (event_id, "
     "row_label, seat_number) in seats makes every seat position unambiguous; UNIQUE on seat_id in "
     "tickets makes a second sale of the same seat impossible at the database level; and the "
     "version column in seats drives JPA optimistic locking, so a concurrent update is detected "
     "rather than silently lost.")
figure(doc, "d5-er.jpg", "Figure 2.5  Entity-relationship diagram of the persisted schema.",
       width=5.2)

heading(doc, "2.6 Module Description", 2)
data_table(
    doc,
    ["Module", "Package", "Responsibility"],
    [
        ["Reservation core", "`com.tiet.ticketing.lock`",
         "The in-memory lock table: atomic per-seat claims, all-or-nothing group holds, expiry, "
         "and the per-customer seat limit enforced with striped locks."],
        ["Domain model", "`com.tiet.ticketing.domain`",
         "JPA entities for events, seats, bookings, tickets and payments, and their status and "
         "category enumerations."],
        ["Persistence", "`com.tiet.ticketing.repository`",
         "Spring Data JPA repositories, including the aggregate seat counts used by the line-up."],
        ["Reservation service", "`com.tiet.ticketing.service`",
         "The three-stage booking flow and refunds, the transactional commit, the seat-map read "
         "model, the live-update broadcaster and publisher, the hold sweeper and the simulated gateway."],
        ["Security and configuration", "`com.tiet.ticketing.config`",
         "Spring Security rules, the staff account, typed application properties and the wiring "
         "of the lock manager."],
        ["Web layer", "`com.tiet.ticketing.web`",
         "REST and page controllers, the per-IP rate limiter, session-to-holder mapping and the "
         "uniform error handler."],
        ["Barcodes", "`com.tiet.ticketing.barcode`",
         "Code 39 encoding of ticket codes into SVG path data."],
        ["Presentation", "`resources/templates + static`",
         "Thymeleaf pages built from shared fragments, the seat-map script, the print script and "
         "the box-office stylesheet."],
        ["Bootstrap", "`com.tiet.ticketing.bootstrap`",
         "Seeds a demo line-up of seven events, from a 72-seat chef's table to a 704-seat "
         "stadium, each with its own prices; runs only when the database is empty."],
    ],
    widths=[1.35, 1.75, 3.2],
    caption="Table 2.1  Module responsibilities.",
    font_size=9.5,
)

# ============================================================== CHAPTER 3
heading(doc, "Chapter 3: Implementation", 1, page_break_before=True)

heading(doc, "3.1 Technologies and Tools Used", 2)
data_table(
    doc,
    ["Technology", "Version", "Role in the project"],
    [
        ["Java", "17 (Temurin)", "Language: records, enumerations, switch expressions, text "
                                 "blocks and java.util.concurrent."],
        ["Spring Boot", "3.3.5", "Application framework, auto-configuration, embedded Tomcat."],
        ["Spring MVC", "6.1.x", "REST controllers, page controllers, Server-Sent Events."],
        ["Spring Security", "6.3.x", "Staff login, CSRF protection, security headers, bcrypt."],
        ["Spring Data JPA", "3.3.x", "Repository abstraction over the persistence layer."],
        ["Hibernate ORM", "6.5.x", "JPA provider, schema validation, optimistic locking."],
        ["H2 Database", "2.2.x", "Embedded database in MySQL compatibility mode, file-backed."],
        ["Thymeleaf", "3.1.x", "Server-side HTML templating with shared fragments."],
        ["Bean Validation", "Jakarta 3.0", "Declarative request validation on DTOs."],
        ["JUnit 5, AssertJ, Mockito", "5.10 / 3.25 / 5.11", "Unit, concurrency, security and web tests."],
        ["Apache Maven", "3.9.9", "Build, dependency management, Surefire and Failsafe."],
        ["ZXing (zxing-cpp)", "2.x", "Used only to verify independently that ticket barcodes decode."],
        ["Fonts", "Google Fonts", "Anton, Archivo and IBM Plex Mono for the box-office design."],
    ],
    widths=[1.6, 1.25, 3.45],
    caption="Table 3.1  Technology stack.",
)

heading(doc, "3.2 Project Structure / Package Structure", 2)
code_block(doc, r"""
ticketing-engine/
|-- pom.xml                                 Spring Boot parent, Security, Surefire + Failsafe
|-- database/
|   |-- schema.sql                          the database script: 5 tables, keys, CHECKs
|   |-- seed.sql                            the 7-event demo line-up (2,172 seats)
|   \-- queries.sql                         sales reports and integrity checks
|-- src/main/java/com/tiet/ticketing/
|   |-- TicketingApplication.java           entry point, @EnableScheduling
|   |-- barcode/Code39.java                 ISO/IEC 16388 encoder -> SVG path
|   |-- bootstrap/DataSeeder.java           seeds 7 events (72 to 704 seats) on first start
|   |-- config/
|   |   |-- SecurityConfig.java             staff login, CSRF, CSP and other headers
|   |   |-- TicketingProperties.java        @ConfigurationProperties("ticketing")
|   |   \-- LockConfig.java                 exposes Clock and SeatLockManager as beans
|   |-- domain/                             Event, Seat, Booking, Ticket, Payment + 5 enums
|   |-- dto/                                SeatView, SeatMapView, SeatDelta, HoldRequest,
|   |                                       HoldResponse, CheckoutRequest, BookingView, ...
|   |-- exception/                          TicketingException + 8 typed subclasses
|   |-- lock/
|   |   |-- SeatHold.java                   record: one temporary lock
|   |   |-- HoldOutcome.java                record: held, newly claimed, conflicts
|   |   \-- SeatLockManager.java            THE CONCURRENCY CORE (plain Java, no Spring)
|   |-- repository/                         Event, Seat, Booking and Payment repositories
|   |-- service/
|   |   |-- ReservationService.java         hold -> pay -> commit, and refunds
|   |   |-- BookingCommitService.java       stage 3, @Transactional in its own bean
|   |   |-- SeatMapService.java             snapshots and deltas of the seat map
|   |   |-- SeatMapBroadcaster.java         change marks + Server-Sent Events fan-out
|   |   |-- SeatUpdatePublisher.java        @Scheduled 200 ms coalesced push
|   |   |-- HoldSweeper.java                @Scheduled expiry sweep
|   |   |-- BookingService.java             ticket page and back-office read model
|   |   \-- PaymentGateway.java  SimulatedPaymentGateway.java
|   \-- web/                                controllers, RateLimitFilter, HolderIdResolver,
|                                           GlobalExceptionHandler
|-- src/main/resources/
|   |-- application.properties              engine, security and cookie settings
|   |-- application-demo.properties         fixed staff password for presentations
|   |-- templates/                          fragments/chrome, index, seatmap, booking,
|   |                                       admin, login, error, error-page
|   \-- static/                             css/app.css, js/seatmap.js, js/booking.js
|-- src/test/java/...                       68 tests in 10 classes
\-- docs/                                   LoadTest.java, verify_barcode.py, diagrams,
                                            screenshots, this report's generator
""")

heading(doc, "3.3 Description of Classes and Interfaces", 2)
data_table(
    doc,
    ["Class or interface", "Kind", "Description"],
    [
        ["SeatLockManager", "class",
         "The concurrency core. A ConcurrentMap per event from seat id to SeatHold, plus 256 "
         "ReentrantLock stripes chosen by hashing the customer's id. Provides acquire, release, "
         "releaseAll, releaseExact, extendForCheckout and sweepExpired. Takes a Clock in its "
         "constructor so tests can move time forward without sleeping."],
        ["SeatHold", "record",
         "Immutable description of one lock: seat, event, holder, acquisition and expiry times."],
        ["HoldOutcome", "record",
         "Result of a hold attempt: every hold the customer now owns, the ones claimed by this "
         "call (so the call can be undone exactly), or the seats lost to someone else."],
        ["ReservationService", "class",
         "The booking flow. Claims seats and then verifies them, extends holds for checkout, "
         "charges the card, delegates the commit, and on failure refunds the charge and reports "
         "truthfully what happened to the money."],
        ["BookingCommitService", "class",
         "Stage three alone: @Transactional with REQUIRES_NEW propagation and READ_COMMITTED "
         "isolation. Re-verifies the seats, checks the amount charged, and saves the booking."],
        ["SeatMapService", "class",
         "Builds full seat-map snapshots and the small deltas used for live updates by merging "
         "stored seat rows with the in-memory lock table."],
        ["SeatMapBroadcaster", "class",
         "Records which seats changed, hands them to the publisher in one atomic drain, and fans "
         "versioned deltas out to the SseEmitters of each event."],
        ["SeatUpdatePublisher", "class",
         "Every 200 ms, drains the change marks and publishes one delta per event that has viewers."],
        ["HoldSweeper", "class",
         "Every five seconds, removes expired holds and marks their seats as changed."],
        ["PaymentGateway", "interface",
         "charge returns a transaction reference or throws PaymentDeclinedException; refund "
         "returns a captured charge."],
        ["SecurityConfig", "class",
         "Spring Security filter chain: staff-only back office, form login, CSRF, Content-"
         "Security-Policy, frame and referrer headers, and JSON errors for refused API calls."],
        ["RateLimitFilter", "class",
         "Token bucket per IP on /api and /bookings, running before security, with idle buckets "
         "evicted every minute."],
        ["Code39", "final class",
         "Encodes text as Code 39 and returns SVG path data one unit tall."],
        ["TicketingException", "abstract class",
         "Base of the business exceptions; each carries an HTTP status and a stable error code."],
    ],
    widths=[1.45, 0.85, 4.0],
    caption="Table 3.2  Principal classes and interfaces.",
)

heading(doc, "3.4 Implementation of Major Modules", 2)

para(doc, "Stage 1 — the atomic seat claim", size=12.5, bold=True, space_before=8, space_after=4)
body(doc,
     "The correctness of stage one rests on one property of ConcurrentHashMap.compute: the "
     "remapping function runs atomically for a given key, so no other thread can see or change "
     "that key while it runs. Claiming a seat is therefore a single atomic check-and-set. If the "
     "seat is free, or its hold has expired, the caller's new hold replaces it; otherwise the "
     "existing hold is kept. Comparing the returned object with the caller's candidate shows which "
     "happened. No lock spans more than one seat and there is no global lock anywhere. The table is "
     "partitioned by event, so a rush on one show never slows down lookups for another.")
code_block(doc, """
for (Long seatId : fresh) {
    SeatHold candidate = new SeatHold(seatId, eventId, holderId, now, deadline);
    // Atomic per-key check-and-set: free (absent or expired) -> ours, otherwise unchanged.
    SeatHold winner = table.compute(seatId, (id, existing) ->
            existing == null || existing.isExpired(now) ? candidate : existing);
    if (winner == candidate) {
        claimed.add(candidate);
    } else {
        conflicts.add(seatId);
    }
}

if (!conflicts.isEmpty()) {
    // Roll back the partial claim so a group booking is all-or-nothing.
    claimed.forEach(h -> table.remove(h.seatId(), h));
    return new HoldOutcome(List.of(), List.of(), conflicts);
}
""", "Listing 3.1  SeatLockManager.acquire — the atomic claim and the all-or-nothing rollback.")

para(doc, "Lock first, then verify", size=12.5, bold=True, space_before=10, space_after=4)
body(doc,
     "An earlier version of this method checked whether a seat was sold and only then took the "
     "lock. That leaves a gap: another customer's commit can land between the check and the lock, "
     "and the late customer would then hold, and go on to pay for, a seat that no longer exists. "
     "The order is now reversed. A seller releases its hold only after its commit is durable, so "
     "anyone who obtains the lock after that release is guaranteed to read the seat as BOOKED. The "
     "cheap check before the lock is kept as a fast path that turns away visibly sold seats "
     "without touching the lock table; the authoritative check is the one after it.")
code_block(doc, """
HoldOutcome outcome = lockManager.acquire(eventId, requestedIds, holderId);
if (!outcome.isSuccess()) {
    return lostRace(outcome.conflicts());          // tell the customer which seats were taken
}

// Authoritative check, now that we own the locks.
List<Long> claimedIds = outcome.claimed().stream().map(SeatHold::seatId).toList();
if (!claimedIds.isEmpty()) {
    List<String> soldMeanwhile = soldLabels(seatRepository.findByEventIdAndIdIn(eventId, claimedIds));
    if (!soldMeanwhile.isEmpty()) {
        lockManager.releaseExact(outcome.claimed());   // undo exactly what this call took
        throw new SeatUnavailableException(soldMeanwhile);
    }
    broadcaster.markChanged(eventId, claimedIds);
}
""", "Listing 3.2  ReservationService.hold — claim, then verify (simplified).")

para(doc, "The per-customer limit", size=12.5, bold=True, space_before=10, space_after=4)
body(doc,
     "The six-seat limit spans several map entries, so per-key atomicity alone cannot enforce it: "
     "six parallel requests from six browser tabs could all pass the check before any of them "
     "inserted. Requests from the same customer are therefore serialised on a ReentrantLock. "
     "Rather than one lock per session, which would grow without bound during a rush, the manager "
     "keeps a fixed array of 256 locks and picks one by hashing the customer's id. The same "
     "customer always maps to the same lock; two different customers only wait for each other in "
     "the rare case they share one, and then for microseconds.")

para(doc, "Stages 2 and 3 — pay, commit, or compensate", size=12.5, bold=True,
     space_before=10, space_after=4)
body(doc,
     "Before charging, the hold is extended past the gateway's expected latency plus a margin, so "
     "it cannot expire mid-payment; an expired hold is never revived. The charge then runs with no "
     "transaction open. A card charge and a database write can never be made atomic together, so "
     "the design accepts that the commit may fail after the money has been taken and handles it "
     "explicitly: the holds are released, the charge is refunded, and the customer receives an "
     "error that states plainly that the money has been returned. If the refund itself fails, the "
     "message says the payment is flagged for a manual refund and never claims otherwise.")
code_block(doc, """
String txnRef = paymentGateway.charge(request.cardNumber(), request.cvv(), amount);

Booking booking;
try {
    booking = commitService.commit(eventId, seatIds, request, txnRef, amount);
} catch (RuntimeException commitFailure) {
    lockManager.releaseExact(holds);
    broadcaster.markChanged(eventId, seatIds);
    throw compensate(txnRef, amount, commitFailure);   // refund, then report truthfully
}

lockManager.releaseExact(holds);
broadcaster.markChanged(eventId, seatIds);
return booking.getBookingRef();
""", "Listing 3.3  ReservationService.checkout — stages two and three with compensation.")
body(doc,
     "The commit lives in its own bean for a concrete reason. Spring implements @Transactional "
     "with a proxy, and a call between two methods of the same class bypasses that proxy, so the "
     "annotation would be silently ignored and the seat updates never flushed. Inside the real "
     "transaction every seat is re-read, the total is compared with the amount charged, and the "
     "booking is saved together with its tickets and payment.")

para(doc, "Live updates without a refetch storm", size=12.5, bold=True, space_before=10, space_after=4)
body(doc,
     "The first version told every viewer that something had changed and let each one download "
     "the whole seat map again. With V viewers and H holds per second, that means V times H full "
     "maps per second, which collapses under exactly the load the system exists for. Now writers "
     "only record which seats changed. A publisher drains those marks every 200 milliseconds, "
     "looks up the current state of just those seats once, and sends one small delta to every "
     "viewer of that event. A burst of a thousand holds becomes a handful of messages, and no "
     "browser downloads the map again. The delta never says who holds a seat, only that it is "
     "held, so one customer's activity is not exposed to another.")
code_block(doc, """
public void markChanged(long eventId, Collection<Long> seatIds) {
    pending.compute(eventId, (id, set) -> {          // per-key lock: add is atomic
        Set<Long> target = set == null ? new HashSet<>() : set;
        target.addAll(seatIds);
        return target;
    });
}

public Map<Long, Set<Long>> drainPending() {
    Map<Long, Set<Long>> drained = new HashMap<>();
    for (Long eventId : pending.keySet()) {
        Set<Long> seats = pending.remove(eventId);    // same per-key lock: no mark is lost
        if (seats != null && !seats.isEmpty()) {
            drained.put(eventId, seats);
        }
    }
    return drained;
}
""", "Listing 3.4  SeatMapBroadcaster — coalescing seat changes without losing any.")
body(doc,
     "Each delta carries a version number. The browser keeps any delta that arrives while a full "
     "snapshot is loading and re-applies the ones newer than the snapshot, so a slow snapshot can "
     "never overwrite fresher information. This was checked in the running application: another "
     "customer's hold appeared on an open seat map with the counters updated, and the page made no "
     "additional seat-map request.")

para(doc, "Security of the web layer", size=12.5, bold=True, space_before=10, space_after=4)
body(doc,
     "A review of the first version found that the back office was open to anyone and listed "
     "customer names. The web layer is now protected as follows.")
data_table(
    doc,
    ["Threat", "Control"],
    [
        ["Anyone reading customer data in the back office",
         "Spring Security form login; the staff password is stored as a bcrypt hash and is "
         "generated randomly at start-up unless one is configured."],
        ["Another website acting on a customer's session (cross-site request forgery)",
         "A CSRF token is required on every POST and DELETE. The page reads it from a meta tag and "
         "sends it as a header; requests without it receive 403 CSRF_REJECTED. The session cookie "
         "is also SameSite=Lax and HttpOnly."],
        ["Injected script (cross-site scripting)",
         "Thymeleaf escapes all output, and the Content-Security-Policy allows scripts only from "
         "this site, so even an injected script tag would not run. No inline scripts or styles are used."],
        ["Click-jacking", "frame-ancestors 'none' and X-Frame-Options: DENY."],
        ["Request floods and booking-reference guessing",
         "Token bucket per IP on /api and /bookings, applied before any security or session work."],
        ["Personal data on shareable pages",
         "The ticket page masks the customer's email, for example g•••••t@example.com."],
        ["Database console exposure",
         "The H2 web console, which runs arbitrary SQL and has had remote-code-execution flaws, is disabled."],
    ],
    widths=[2.2, 4.1],
    caption="Table 3.3  Security controls.",
    font_size=9.5,
)

para(doc, "Tickets with real barcodes", size=12.5, bold=True, space_before=10, space_after=4)
body(doc,
     "Each ticket code is printed as a Code 39 barcode (ISO/IEC 16388), the symbology used on "
     "printed tickets because every handheld scanner reads it and it needs no check digit. Each "
     "character is nine elements, alternating bar and space, of which exactly three are wide; the "
     "message is framed by the '*' start and stop character. The encoder emits a vector SVG path "
     "one unit tall, so the barcode prints sharply at any size. Correctness was checked "
     "independently: the paths served on a real ticket page were rasterised and decoded with the "
     "ZXing library, and all three decoded to the exact codes printed beneath them.")
code_block(doc, """
for (int c = 0; c < framed.length(); c++) {
    String pattern = PATTERNS.get(framed.charAt(c));     // e.g. 'A' -> "100001001"
    for (int element = 0; element < 9; element++) {
        int w = pattern.charAt(element) == '1' ? WIDE : NARROW;
        if (element % 2 == 0) {                          // even elements are bars
            path.append('M').append(x).append(" 0h").append(w).append("v1h-").append(w).append('z');
        }
        x += w;
    }
    if (c < framed.length() - 1) {
        x += NARROW;                                     // inter-character gap
    }
}
""", "Listing 3.5  Code39.encode — from characters to bars.")

para(doc, "The interface", size=12.5, bold=True, space_before=10, space_after=4)
body(doc,
     "The interface is designed as a box office rather than a dashboard: ticket-paper background, "
     "black ink and a single stamp red, with condensed poster type for headings and a monospaced "
     "face for anything a ticket machine would print. The seat map is drawn as a real auditorium. "
     "Rows are arcs around the stage, split into three blocks by two aisles, with a cross-aisle "
     "between price tiers and a faint guide along each row so its letter is easy to follow. The "
     "radius of the curve is calculated from the widest row, so no row bends more than about 36 "
     "degrees either side of centre: the same code draws a gentle fan for a 32-seat-wide stadium "
     "and a compact room for a 12-seat-wide tasting table, whose front is labelled KITCHEN instead "
     "of STAGE. Held seats are hatched, sold seats are solid, and the customer's own seats are red. "
     "The map can be used entirely from the keyboard, and every seat has a spoken label such as "
     "“Row A seat 14, VIP, ₹9,500, free”.")
code_block(doc, """
var theta = (offsets[col] - mid) / r;           // position along the row -> angle
var p = polar(r, theta);                        // x = r sin(theta), y = r cos(theta)
var g = svg('g', {
    'class': 'seat', role: 'button', tabindex: '-1', 'data-id': seat.id,
    transform: 'translate(' + p.x.toFixed(2) + ' ' + p.y.toFixed(2) + ')'
             + ' rotate(' + (-theta * 180 / Math.PI).toFixed(2) + ')'   // face the stage
}, layer);
""", "Listing 3.6  seatmap.js — placing each seat on its row's arc, facing the stage.")

heading(doc, "3.5 Exception Handling", 2)
body(doc,
     "Every business failure is a typed exception that extends TicketingException and carries its "
     "own HTTP status and a stable code. The REST layer therefore needs no chain of instanceof "
     "checks: one handler maps any business exception to a single ApiError body containing a "
     "code, a message, optional field details and a timestamp. Pages get a rendered error page "
     "instead of JSON.")
data_table(
    doc,
    ["Exception", "Status", "Code", "Raised when"],
    [
        ["SeatUnavailableException", "409", "`SEAT_UNAVAILABLE`",
         "A seat is already sold, or sold just before the lock was taken."],
        ["CheckoutRolledBackException", "409", "`SEAT_TAKEN_REFUNDED`",
         "The commit lost the seat after the charge; the charge was refunded."],
        ["CheckoutRolledBackException", "503", "`BOOKING_FAILED_REFUNDED`",
         "The commit failed for another reason; the charge was refunded."],
        ["CheckoutRolledBackException", "503", "`REFUND_PENDING`",
         "The commit and the automatic refund both failed; flagged for a manual refund."],
        ["HoldExpiredException", "410", "`HOLD_EXPIRED`", "Checkout with no live hold."],
        ["HoldLimitExceededException", "422", "`HOLD_LIMIT_EXCEEDED`",
         "More than six seats for one customer and event."],
        ["PaymentDeclinedException", "402", "`PAYMENT_DECLINED`",
         "The gateway refused the card; the hold is kept for a retry."],
        ["InvalidRequestException", "400", "`INVALID_REQUEST`",
         "A seat id from another event, or no seats selected."],
        ["ResourceNotFoundException", "404", "`NOT_FOUND`", "Unknown event or booking reference."],
        ["MethodArgumentNotValidException", "400", "`VALIDATION_FAILED`",
         "Bean Validation rejected the request; field errors are listed."],
        ["Missing or wrong CSRF token", "403", "`CSRF_REJECTED`",
         "A write without the session's token; answered by Spring Security."],
        ["Rate limit exceeded", "429", "`RATE_LIMITED`", "The client's token bucket is empty."],
    ],
    widths=[1.9, 0.55, 1.65, 2.2],
    caption="Table 3.4  The error contract.",
    font_size=9.5,
)
body(doc,
     "Two cases deserve a note. The generic handler for unexpected errors used to say “no "
     "money was taken”, which the handler has no way of knowing; it now makes no claim about "
     "payment, and only the checkout path, which does know, talks about refunds. And a browser "
     "that leaves a page aborts its event stream on a response already committed as "
     "text/event-stream; writing an error body there is impossible, so that case is logged at "
     "debug level instead of producing a second, misleading error.")

heading(doc, "3.6 Collection Framework Usage", 2)
body(doc,
     "In the reservation core the choice of collection is the concurrency strategy itself.")
data_table(
    doc,
    ["Collection", "Where", "Why that type"],
    [
        ["`ConcurrentMap<Long, ConcurrentMap<Long, SeatHold>>`", "Lock table",
         "Per-key atomic compute and conditional remove give exclusive claims with no global "
         "lock; the outer map partitions holds by event."],
        ["`ReentrantLock[256]` (striped)", "Per-customer limit",
         "Bounded memory however many sessions arrive; the same customer always maps to the same stripe."],
        ["`ConcurrentMap<Long, Set<Long>>`", "Pending seat changes",
         "compute adds and remove drains under the same per-key lock, so no change is lost."],
        ["`CopyOnWriteArrayList<SseEmitter>`", "Live viewers per event",
         "Sends are frequent and lock-free; subscribing and unsubscribing are rare."],
        ["`ConcurrentHashMap<String, Bucket>`", "Rate limiter",
         "One token bucket per client IP, evicted when idle."],
        ["`LinkedHashMap<String, List<SeatView>>`", "Seat-map snapshot",
         "Keeps rows A to J in order so the map draws without re-sorting."],
        ["`Map.ofEntries`", "Code 39 table",
         "An immutable, compile-time table from character to bar pattern."],
        ["`List.of`, `List.copyOf`, records", "Holds, outcomes, DTOs",
         "Immutable values that are safe to hand from one thread to another."],
        ["`Collectors.toMap`, `groupingBy`", "Seat lookup, sweeper",
         "Index seats by id in one pass; group expired holds by event."],
    ],
    widths=[2.15, 1.35, 2.8],
    caption="Table 3.5  Collection choices and their justification.",
    font_size=9.5,
)

heading(doc, "3.7 Database Connectivity", 2)
body(doc,
     "Persistence uses Spring Data JPA over Hibernate, with HikariCP as the connection pool and an "
     "embedded H2 database in MySQL compatibility mode, so the generated SQL matches what a MySQL "
     "deployment would receive. The database is stored in a file, so bookings survive a restart. "
     "Repositories are interfaces; Spring supplies their implementations, and the few aggregate "
     "queries are written in JPQL. Open-session-in-view is disabled, so no web request can keep a "
     "database connection open while the user reads a page.")
code_block(doc, """
spring.datasource.url=jdbc:h2:file:./data/seatsync;MODE=MySQL;DATABASE_TO_LOWER=TRUE;AUTO_SERVER=TRUE
spring.sql.init.mode=always
spring.jpa.hibernate.ddl-auto=validate
spring.jpa.open-in-view=false
spring.h2.console.enabled=false

server.servlet.session.cookie.same-site=lax
server.servlet.session.cookie.http-only=true

ticketing.hold-ttl=10m
ticketing.sweep-interval=PT5S
ticketing.broadcast-interval=PT0.2S
ticketing.max-seats-per-holder=6
ticketing.payment-latency=400ms
ticketing.admin.password=${ADMIN_PASSWORD:}
""", "Listing 3.7  application.properties (excerpt).")
body(doc,
     "The database script is the single source of truth for the schema. database/schema.sql "
     "declares the five tables with named primary keys, foreign keys, UNIQUE constraints and "
     "CHECK constraints; one of these, CHECK (status IN ('AVAILABLE', 'BOOKED')) on seats, "
     "makes it impossible to persist a hold, because holds exist only in memory. Maven packages "
     "the script into the jar, Spring runs it on every start (it only creates missing tables), and "
     "ddl-auto=validate makes Hibernate compare each entity with the real columns. This check "
     "found a genuine mismatch during development: the card_last4 column was CHAR(4) in the script "
     "but VARCHAR in the entity. database/seed.sql loads the same demo line-up as the Java seeder, "
     "and database/queries.sql holds sales reports and four integrity checks that must return no "
     "rows. DatabaseScriptTest runs all three scripts on a fresh database and compares the seeded "
     "seats with the Java seeder's, seat by seat.")
body(doc,
     "Three persistence decisions support the concurrency design. The seats table has a @Version "
     "column, so Hibernate adds the version to every UPDATE and raises an optimistic-locking "
     "failure if another transaction changed the row first. The tickets table has a UNIQUE "
     "constraint on seat_id, the final, application-independent guarantee that one seat yields at "
     "most one ticket. And the query behind the back office's recent bookings fetches only the "
     "event eagerly: an earlier version also fetch-joined the tickets, which made Hibernate apply "
     "the “top 10” limit in memory after loading every booking in the table.")
code_block(doc, """
@Entity
@Table(name = "tickets",
        uniqueConstraints = @UniqueConstraint(name = "uk_ticket_seat", columnNames = "seat_id"))
public class Ticket {
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "booking_id", nullable = false)
    private Booking booking;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "seat_id", nullable = false)
    private Seat seat;
    ...
}
""", "Listing 3.8  The constraint that makes double booking impossible at the database level.")

heading(doc, "3.8 Important Code Snippets", 2)
para(doc, "Proving the race is won exactly once", size=12.5, bold=True, space_before=6, space_after=4)
body(doc,
     "The central claim is tested directly. Two hundred threads are held at a CountDownLatch and "
     "released together to claim one seat; exactly one may succeed.")
code_block(doc, """
for (int i = 0; i < threads; i++) {
    String holder = "customer-" + i;
    pool.submit(() -> {
        startGate.await();                         // release every thread at the same moment
        HoldOutcome outcome = locks.acquire(EVENT, List.of(42L), holder);
        if (outcome.isSuccess()) {
            winners.incrementAndGet();
        }
        ...
    });
}
startGate.countDown();
assertThat(finished.await(20, TimeUnit.SECONDS)).isTrue();
assertThat(winners.get()).as("exactly one customer may hold a seat").isEqualTo(1);
""", "Listing 3.9  The 200-thread race test (abridged).")

para(doc, "Testing the window that races only hit by chance", size=12.5, bold=True,
     space_before=8, space_after=4)
body(doc,
     "Real races hit the gap between “checked” and “locked” only occasionally, so "
     "a concurrency test cannot prove it is closed. A deterministic unit test does: the mocked "
     "repository answers “free” to the first read and “sold” to the second, and the "
     "test asserts that the seat ends up unheld and nothing is announced.")
code_block(doc, """
when(seatRepository.findByEventIdAndIdIn(EVENT, List.of(SEAT)))
        .thenReturn(List.of(freeWhenChecked), List.of(soldByTheTimeWeLocked));

assertThatThrownBy(() -> service.hold(EVENT, new HoldRequest(List.of(SEAT)), "late"))
        .isInstanceOf(SeatUnavailableException.class);

assertThat(locks.isHeldBy(EVENT, SEAT, "late")).as("the claim was undone").isFalse();
verify(broadcaster, never()).markChanged(anyLong(), anyCollection());
""", "Listing 3.10  ReservationServiceTest — the check-then-lock gap is closed.")

para(doc, "The REST surface", size=12.5, bold=True, space_before=8, space_after=4)
data_table(
    doc,
    ["Method and path", "Purpose"],
    [
        ["`GET /api/session`", "Start a session and receive its CSRF token (for API clients)."],
        ["`GET /api/events`", "Line-up with live availability counts."],
        ["`GET /api/events/{id}/seats`", "Full seat-map snapshot, from this session's point of view."],
        ["`GET /api/events/{id}/stream`", "Server-Sent Events: versioned seat deltas."],
        ["`POST /api/events/{id}/holds`", "Stage 1: hold the selected seats, all or nothing."],
        ["`GET /api/events/{id}/holds`", "This session's current holds, for reloading the page."],
        ["`DELETE /api/events/{id}/holds/{seatId}`", "Release one held seat."],
        ["`DELETE /api/events/{id}/holds`", "Release every held seat."],
        ["`POST /api/events/{id}/checkout`", "Stages 2 and 3: charge, then confirm or refund."],
        ["`GET /api/bookings/{ref}`", "A confirmed booking."],
    ],
    widths=[2.6, 3.7],
    caption="Table 3.6  JSON API. Every POST and DELETE requires the CSRF header.",
)

# ============================================================== CHAPTER 4
heading(doc, "Chapter 4: Results and Screenshots", 1, page_break_before=True)

heading(doc, "4.1 Main Application Screen", 2)
body(doc,
     "The line-up holds seven demo events of four kinds: three concerts, a comic-con main stage, a "
     "cosplay final, a stand-up show and a seated food event. Their venues range from a 72-seat "
     "chef's table to a 704-seat stadium, and each has its own prices. Filter buttons narrow the "
     "list to one kind of event. Each show has a date block, a strip showing how full it is (solid "
     "for sold, hatched for held) and live counts, and the black ticker at the top of every page "
     "scrolls the availability of every show, including how many seats are on hold at that moment.")
figure(doc, "01-lineup.jpg", "Figure 4.1  The line-up page with its event-type filters.")

heading(doc, "4.2 Functional Screenshots", 2)
body(doc,
     "The next figure is the central result. Three independent sessions are on the 504-seat Ado "
     "show. This browser holds A14, A15 and D13, shown in red. A second customer, working through "
     "the API, holds B13 to B16, and a third holds G15; both appear hatched and cannot be clicked. "
     "They appeared without a page refresh, pushed as deltas. The stub on the right counts down "
     "the hold and totals the selection, and the pay button names the exact amount. The rows curve "
     "around the stage in three price bands, and the curve adapts to the size of the venue: the "
     "same code draws the 72-seat chef's table, where the front reads KITCHEN, and the 704-seat "
     "stadium.")
figure(doc, "02-seatmap-two-customers.jpg",
       "Figure 4.2  Three customers on one show: red seats belong to this session, hatched seats "
       "to others, pushed live.")
body(doc,
     "After payment, the customer receives one ticket per seat: admit-one tickets with a tear-off "
     "stub, the seat in large type, and a Code 39 barcode of the ticket code. The page prints cleanly "
     "with the site navigation removed.")
figure(doc, "05-tickets.jpg", "Figure 4.3  Booking SSYQVHWR: barcoded tickets for A14 and A15 (D13 below).")
body(doc,
     "Staff who sign in see the back office: live figures, including seats on hold, holds expired, "
     "live viewers, deltas pushed and automatic refunds, then the per-show inventory and the raw "
     "lock table, showing which session holds which seat and for how much longer.")
figure(doc, "07-back-office.jpg", "Figure 4.4  The back office.")

heading(doc, "4.3 Input and Output Demonstrations", 2)
body(doc,
     "The payment form is validated on both sides: the browser checks field types, and the server "
     "re-validates every field with Bean Validation. The amount on the button is calculated by the "
     "server from the held seats, never from anything the browser sends.")
figure(doc, "03-checkout-form.jpg", "Figure 4.5  The stub with three seats held and the payment form filled in.")
body(doc,
     "The barcodes were verified end to end. The verifier fetches the ticket page from the running "
     "server, rasterises each barcode exactly as served, as a printer would, and decodes it with "
     "ZXing, the engine used by most phone scanners:")
code_block(doc, """
> python docs/verify_barcode.py http://localhost:8080/bookings/SSYQVHWR
PASS  expected TKT-ZU54XZZ4AU   decoded [('TKT-ZU54XZZ4AU', 'Code39')]
PASS  expected TKT-54BEU74EUX   decoded [('TKT-54BEU74EUX', 'Code39')]
PASS  expected TKT-WKZ8829YMU   decoded [('TKT-WKZ8829YMU', 'Code39')]

3/3 barcodes decoded to the printed ticket code
""", "Listing 4.1  Independent barcode verification.")
body(doc,
     "The live-update path was measured in the running application. With the Ado seat map open, a "
     "third customer held seat H20 through the API. The page was then inspected:")
code_block(doc, """
before:  seat-map requests = 1   H20 = "free"           on hold: 5
         (third customer holds H20)
after:   seat-map requests = 1   H20 = "on hold for someone else"   on hold: 6
""", "Listing 4.2  A live update arrived without any new seat-map download.")

heading(doc, "4.4 Error Handling Demonstrations", 2)
body(doc,
     "A declined payment uses the published test card ending 0000. The gateway checks the Luhn "
     "checksum first, as a real processor would, and then refuses the charge. The reason appears in "
     "the stub, and the hold survives: the clock keeps counting and the three seats stay red, so "
     "the customer can fix the card without losing them. No booking or payment row is written.")
figure(doc, "04-payment-declined.jpg", "Figure 4.6  A declined card: the seats stay held for a retry.")
body(doc,
     "The back office is not reachable without signing in; anonymous visitors are redirected to "
     "the staff sign-in page, whose form carries a CSRF token inserted automatically by Thymeleaf.")
figure(doc, "06-login.jpg", "Figure 4.7  Staff sign-in, shown when an anonymous visitor opens /admin.",
       width=5.6)
body(doc,
     "Unknown pages and unknown booking references return a real 404 status and a stamped error "
     "page instead of a stack trace.")
figure(doc, "08-not-found.jpg", "Figure 4.8  An unknown booking reference.", width=5.6)
body(doc, "The security controls were exercised against the running server:")
code_block(doc, """
POST /api/events/4/holds  without CSRF token  -> HTTP 403 CSRF_REJECTED
POST /api/events/4/holds  with CSRF token     -> success=True holds=C11

70 back-to-back requests from one IP          -> HTTP 200 x 53, HTTP 429 x 17
""", "Listing 4.3  CSRF enforcement and rate limiting, observed live.")
data_table(
    doc,
    ["Scenario", "Response", "Behaviour"],
    [
        ["Seat taken by another customer first", "200, success false",
         "The lost seats are listed so the page repaints them; no partial hold is left."],
        ["Seat already sold", "409 SEAT_UNAVAILABLE", "Refused before any lock is taken."],
        ["Seat sold between check and lock", "409 SEAT_UNAVAILABLE",
         "The claim is released exactly; the customer is never charged."],
        ["Seat lost after the card was charged", "409 SEAT_TAKEN_REFUNDED",
         "The charge is refunded in full and the message says so."],
        ["Checkout with no live hold", "410 HOLD_EXPIRED", "Refused before any charge."],
        ["More than six seats", "422 HOLD_LIMIT_EXCEEDED", "Enforced across parallel tabs."],
        ["Seat from another event", "400 INVALID_REQUEST", "Every seat id is checked against the event."],
        ["Malformed card or missing fields", "400 VALIDATION_FAILED",
         "Field errors are listed; the gateway is never contacted."],
        ["Missing CSRF token", "403 CSRF_REJECTED", "JSON error, nothing changes."],
        ["Anonymous visit to the back office", "302 to /login", "Customer data stays private."],
        ["Request flood from one IP", "429 RATE_LIMITED", "Shed before any session work."],
    ],
    widths=[2.05, 1.65, 2.6],
    caption="Table 4.1  Error handling behaviour.",
    font_size=9.5,
)

heading(doc, "4.5 Concurrency Test Results", 2)
body(doc,
     "Sixty-eight automated tests pass with mvn clean verify. Surefire runs sixty-one unit, web, "
     "database and "
     "security tests; Failsafe runs seven full-stack tests against a real database.")
data_table(
    doc,
    ["Test class", "Tests", "What it proves"],
    [
        ["SeatLockManagerTest", "13",
         "Exactly one of 200 threads wins a seat; group holds are all-or-nothing; holds expire; "
         "the sweeper removes only expired holds; the seat limit holds under parallel requests; "
         "events are isolated; checkout extends a live hold but cannot revive an expired one; a "
         "customer cannot release another's seat."],
        ["ConcurrentBookingIT", "7",
         "100 customers race through the full flow and exactly one booking and one ticket row "
         "result, with one charge and no refunds; a 60-customer rush sells each seat at most once "
         "and charges no loser; a seat sold behind a customer's back is refunded in full; a decline "
         "books nothing; deltas report the current state."],
        ["ReservationServiceTest", "5",
         "The check-then-lock gap is closed; commit conflicts and infrastructure failures are "
         "refunded with the right codes; a failed refund is never reported as a refund; a decline "
         "never reaches the commit."],
        ["SeatApiControllerTest", "15",
         "Status codes and error bodies; a missing CSRF token is refused; the back office requires "
         "sign-in; security headers are present; every page renders; the line-up filter works."],
        ["Code39Test", "9", "Every pattern has five bars, four spaces and three wide elements; "
                            "patterns are unique; widths and quiet zones are exact; invalid text is rejected."],
        ["SeatMapBroadcasterTest", "4",
         "40,000 marks from 8 threads while draining: none lost; changes coalesce; versions "
         "increase; the heartbeat removes viewers who have left."],
        ["DataSeederTest", "3",
         "The demo line-up covers every kind of event at sizes from 72 to 704 seats; tiers and "
         "prices follow each listing; rows beyond Z are refused rather than mis-sorted."],
        ["DatabaseScriptTest", "4",
         "schema.sql and seed.sql run on a fresh database and produce the same 2,172 seats as the "
         "Java seeder; the schema itself rejects a second ticket for a seat and a HELD status; "
         "every integrity query in queries.sql returns no rows."],
        ["SimulatedPaymentGatewayTest", "4", "Captures, declines with reasons, Luhn check, last four digits only."],
        ["BookingServiceTest", "4", "Emails are masked on the public ticket page."],
    ],
    widths=[1.75, 0.55, 4.0],
    caption="Table 4.2  Automated test suite.",
    font_size=9.5,
)
code_block(doc, VERIFY_LISTING, "Listing 4.4  Output of mvn clean verify.")

body(doc,
     "The same claim was then tested end to end against a running server with docs/LoadTest.java, "
     "a single-file Java program. Each simulated customer opens its own session and collects its "
     "own CSRF token, then waits at a CountDownLatch; all are released together at one seat. The "
     "per-IP rate limit was raised for this run, because all the clients shared one machine's "
     "address, whereas real customers would arrive from many.")
code_block(doc, """
> java docs/LoadTest.java http://localhost:8080 7 200
Target seat : A1 (id 1469) on event 7
Clients     : 200, each with its own session and CSRF token
  BOOKED                           1
  LOST_RACE (at hold)            199
Requests fired within    : 4.08 ms of each other
Whole race took          : 1478 ms
Bookings created         : 1 [SSM4UFY9]
Charged then refunded    : 0
Seat A1 final status     : BOOKED
RESULT: PASS - exactly one customer booked the seat, and nobody paid for a seat they lost.
""", "Listing 4.5  200 customers, one stadium seat. A 50-customer run: same result, 1.44 ms spread.")
body(doc,
     "An earlier PowerShell load test claimed “50 racing simultaneously”; measuring its firing "
     "times showed a 21.6-second spread, so it was replaced by the Java harness above.")

# ============================================================== REFERENCES
heading(doc, "References", 1, page_break_before=True)
refs = [
    "Goetz, B., Peierls, T., Bloch, J., Bowbeer, J., Holmes, D. and Lea, D., "
    "Java Concurrency in Practice, Addison-Wesley, 2006.",
    "Bloch, J., Effective Java, 3rd edition, Addison-Wesley, 2018.",
    "Kleppmann, M., Designing Data-Intensive Applications, O'Reilly Media, 2017 "
    "(chapter 7, Transactions: isolation levels, lost updates and write skew).",
    "Garcia-Molina, H. and Salem, K., “Sagas”, Proceedings of the ACM SIGMOD "
    "International Conference on Management of Data, 1987, pp. 249–259.",
    "Oracle, Java SE 17 API Specification: java.util.concurrent.ConcurrentHashMap. "
    "https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/util/concurrent/"
    "ConcurrentHashMap.html",
    "Spring, Spring Boot 3.3 Reference Documentation. https://docs.spring.io/spring-boot/3.3/",
    "Spring, Spring Framework Reference: Transaction Management. "
    "https://docs.spring.io/spring-framework/reference/data-access/transaction.html",
    "Spring, Spring Security Reference: Cross Site Request Forgery. "
    "https://docs.spring.io/spring-security/reference/servlet/exploits/csrf.html",
    "Spring, Spring Data JPA Reference Documentation. https://docs.spring.io/spring-data/jpa/reference/",
    "Red Hat, Hibernate ORM 6.5 User Guide: Locking. "
    "https://docs.jboss.org/hibernate/orm/6.5/userguide/html_single/Hibernate_User_Guide.html",
    "Jakarta EE, Jakarta Persistence 3.1 Specification. https://jakarta.ee/specifications/persistence/3.1/",
    "OWASP, Cross-Site Request Forgery Prevention Cheat Sheet. "
    "https://cheatsheetseries.owasp.org/cheatsheets/Cross-Site_Request_Forgery_Prevention_Cheat_Sheet.html",
    "MDN Web Docs, Content-Security-Policy. "
    "https://developer.mozilla.org/en-US/docs/Web/HTTP/Headers/Content-Security-Policy",
    "WHATWG, HTML Living Standard: Server-Sent Events. "
    "https://html.spec.whatwg.org/multipage/server-sent-events.html",
    "ISO/IEC 16388:2007, Information technology — Automatic identification and data capture "
    "techniques — Code 39 bar code symbology specification.",
    "ISO/IEC 7812-1:2017, Identification cards — Identification of issuers "
    "(Annex B: the Luhn check digit algorithm).",
    "ZXing project, zxing-cpp: a C++ port of the ZXing barcode library. https://github.com/zxing-cpp/zxing-cpp",
    "Thymeleaf, Tutorial: Using Thymeleaf. https://www.thymeleaf.org/doc/tutorials/3.1/usingthymeleaf.html",
]
for i, ref in enumerate(refs, start=1):
    p = doc.add_paragraph()
    p.paragraph_format.space_after = Pt(7)
    p.paragraph_format.left_indent = Inches(0.35)
    p.paragraph_format.first_line_indent = Inches(-0.35)
    p.paragraph_format.line_spacing = 1.1
    run = p.add_run(f"[{i}]  {ref}")
    run.font.name = BODY_FONT
    run.font.size = Pt(11)

doc.save(OUT)
print(f"Wrote {OUT}  ({OUT.stat().st_size / 1024:.0f} KB)")
