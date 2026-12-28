import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Scanner;

/**
 * ShelfSense - Library Circulation Management System (DSA academic prototype).
 * Data is kept in memory and is lost when the program exits.
 */
public class ShelfSense {

    static final int LOAN_DAYS = 14;       // loan period
    static final int FINE_PER_DAY = 2;     // rupees per overdue day

    static class Book {
        final int id;
        final String title, author;
        boolean available = true;

        Book(int id, String title, String author) {
            this.id = id;
            this.title = title;
            this.author = author;
        }

        public String toString() {
            return String.format("%-5d %-38s %-24s %s", id, title, author,
                    available ? "Available" : "Issued");
        }
    }

    static class Borrower {
        final String roll, name;

        Borrower(String roll, String name) {
            this.roll = roll;
            this.name = name;
        }
    }

    static class Loan {
        final int bookId;
        final String roll;
        final LocalDate issueDate, dueDate;
        LocalDate returnDate;   // null while the book is still out
        long fine;

        Loan(int bookId, String roll, LocalDate issueDate) {
            this.bookId = bookId;
            this.roll = roll;
            this.issueDate = issueDate;
            this.dueDate = issueDate.plusDays(LOAN_DAYS);
        }
    }

    // ---------------- Data structures ----------------
    // ArrayList kept sorted by book ID, so binary search works.
    private final List<Book> books = new ArrayList<>();
    // Hashing: average O(1) lookup.
    private final Map<String, Borrower> borrowers = new HashMap<>();
    private final Map<Integer, Loan> activeLoans = new HashMap<>();
    private final Map<Integer, Integer> issueCount = new HashMap<>();
    private final List<Loan> history = new ArrayList<>();

    // ---------------- Algorithms ----------------

    /** Recursive binary search. Time O(log n), stack space O(log n). */
    int findIndex(int id, int low, int high) {
        if (low > high) return -(low + 1);          // not found: encodes insert position
        int mid = low + (high - low) / 2;
        int midId = books.get(mid).id;
        if (midId == id) return mid;
        return midId < id ? findIndex(id, mid + 1, high) : findIndex(id, low, mid - 1);
    }

    Book findBook(int id) {
        int i = findIndex(id, 0, books.size() - 1);
        return i >= 0 ? books.get(i) : null;
    }

    /** KMP prefix table: longest proper prefix that is also a suffix. O(m). */
    static int[] prefixTable(String pattern) {
        int[] lps = new int[pattern.length()];
        for (int i = 1, len = 0; i < pattern.length(); ) {
            if (pattern.charAt(i) == pattern.charAt(len)) lps[i++] = ++len;
            else if (len > 0) len = lps[len - 1];
            else lps[i++] = 0;
        }
        return lps;
    }

    /** KMP string matching. O(n + m). */
    static boolean kmpContains(String text, String pattern) {
        if (pattern.isEmpty()) return true;
        int[] lps = prefixTable(pattern);
        for (int i = 0, j = 0; i < text.length(); ) {
            if (text.charAt(i) == pattern.charAt(j)) {
                i++;
                j++;
                if (j == pattern.length()) return true;
            } else if (j > 0) {
                j = lps[j - 1];
            } else {
                i++;
            }
        }
        return false;
    }

    /** Recursion: total of all fines from position i onward. Time O(n), stack O(n). */
    long totalFines(int i) {
        if (i == history.size()) return 0;
        return history.get(i).fine + totalFines(i + 1);
    }

    static long calculateFine(LocalDate due, LocalDate returned) {
        return Math.max(0, ChronoUnit.DAYS.between(due, returned)) * FINE_PER_DAY;
    }

    /**
     * Difference array: books on loan for each day in [from, from + days).
     * A book counts from its issue date up to the day before its return.
     * O(loans + days) instead of O(loans * days).
     */
    int[] loansPerDay(LocalDate from, int days) {
        int[] diff = new int[days + 1];
        for (Loan loan : history) {
            long start = Math.max(0, ChronoUnit.DAYS.between(from, loan.issueDate));
            long end = loan.returnDate == null ? days
                    : Math.min(days, ChronoUnit.DAYS.between(from, loan.returnDate));
            if (start < end) {
                diff[(int) start]++;
                diff[(int) end]--;
            }
        }
        int[] result = new int[days];
        for (int i = 0, running = 0; i < days; i++) {
            running += diff[i];
            result[i] = running;
        }
        return result;
    }

    // ---------------- Operations ----------------

    boolean addBook(int id, String title, String author) {
        int i = findIndex(id, 0, books.size() - 1);
        if (i >= 0) return false;
        books.add(-i - 1, new Book(id, title, author));   // stays sorted, O(n)
        return true;
    }

    boolean addBorrower(String roll, String name) {
        return borrowers.putIfAbsent(roll, new Borrower(roll, name)) == null;
    }

    String issueBook(int id, String roll, LocalDate date) {
        Book book = findBook(id);
        if (book == null) return "No book with that ID.";
        if (!borrowers.containsKey(roll)) return "Borrower not registered.";
        if (!book.available) return "Book is already issued.";
        for (Loan old : history) {
            if (old.bookId == id && date.isBefore(old.returnDate)) {
                return "Issue date is before this book's last return.";
            }
        }
        Loan loan = new Loan(id, roll, date);
        book.available = false;
        activeLoans.put(id, loan);
        history.add(loan);
        issueCount.merge(id, 1, Integer::sum);             // counting
        return "Issued. Due date: " + loan.dueDate;
    }

    String returnBook(int id, LocalDate date) {
        Loan loan = activeLoans.get(id);
        if (loan == null) return "That book is not currently issued.";
        if (date.isBefore(loan.issueDate)) return "Return date is before the issue date.";
        loan.returnDate = date;
        loan.fine = calculateFine(loan.dueDate, date);
        activeLoans.remove(id);
        findBook(id).available = true;
        return "Returned. Fine: Rs. " + loan.fine;
    }

    // ---------------- Console UI ----------------

    private final Scanner in = new Scanner(System.in);

    private String ask(String prompt) {
        while (true) {
            System.out.print(prompt);
            if (!in.hasNextLine()) System.exit(0);
            String s = in.nextLine().trim();
            if (!s.isEmpty()) return s;
        }
    }

    private int askInt(String prompt) {
        while (true) {
            try {
                return Integer.parseInt(ask(prompt));
            } catch (NumberFormatException e) {
                System.out.println("Please enter a whole number.");
            }
        }
    }

    private LocalDate askDate(String prompt) {
        while (true) {
            try {
                return LocalDate.parse(ask(prompt + " (YYYY-MM-DD): "));
            } catch (DateTimeParseException e) {
                System.out.println("Invalid date.");
            }
        }
    }

    private void listBooks(List<Book> list) {
        if (list.isEmpty()) {
            System.out.println("No books found.");
            return;
        }
        System.out.printf("%-5s %-38s %-24s %s%n", "ID", "Title", "Author", "Status");
        list.forEach(System.out::println);
    }

    private void searchTitle() {
        String pattern = ask("Text to find in title: ").toLowerCase();
        List<Book> matches = new ArrayList<>();
        for (Book b : books) {
            if (kmpContains(b.title.toLowerCase(), pattern)) matches.add(b);
        }
        listBooks(matches);
    }

    private void report() {
        System.out.println("Books currently issued: " + activeLoans.size());
        for (Loan loan : activeLoans.values()) {
            System.out.println("  " + findBook(loan.bookId).title + " -> "
                    + borrowers.get(loan.roll).name + " (due " + loan.dueDate + ")");
        }
        System.out.println("Times each book was issued:");
        issueCount.forEach((id, n) -> System.out.println("  " + findBook(id).title + ": " + n));
        System.out.println("Total fines charged: Rs. " + totalFines(0));
    }

    private void dailyActivity() {
        LocalDate from = askDate("Start date");
        int days = askInt("Number of days (1-60): ");
        if (days < 1 || days > 60) {
            System.out.println("Choose between 1 and 60.");
            return;
        }
        int[] counts = loansPerDay(from, days);
        for (int i = 0; i < days; i++) {
            System.out.println(from.plusDays(i) + " : " + counts[i] + " on loan");
        }
    }

    private void seed() {
        addBook(105, "Introduction to Algorithms", "Cormen et al.");
        addBook(101, "Data Structures and Algorithms in Java", "Goodrich and Tamassia");
        addBook(103, "Java: The Complete Reference", "Herbert Schildt");
        addBook(102, "Operating System Concepts", "Silberschatz et al.");
        addBook(104, "Database System Concepts", "Silberschatz et al.");
        addBorrower("S001", "Demo Student One");
        addBorrower("S002", "Demo Student Two");
    }

    private void run() {
        seed();
        while (true) {
            System.out.println("\n===== ShelfSense =====");
            System.out.println("1. List books          6. Issue book");
            System.out.println("2. Add book            7. Return book");
            System.out.println("3. Add borrower        8. Report");
            System.out.println("4. Check availability  9. Books on loan per day");
            System.out.println("5. Search by title     0. Exit");
            switch (askInt("Choice: ")) {
                case 1:
                    listBooks(books);
                    break;
                case 2: {
                    int id = askInt("Book ID: ");
                    boolean ok = addBook(id, ask("Title: "), ask("Author: "));
                    System.out.println(ok ? "Book added." : "That ID already exists.");
                    break;
                }
                case 3: {
                    boolean ok = addBorrower(ask("Roll number: ").toUpperCase(), ask("Name: "));
                    System.out.println(ok ? "Borrower added." : "That roll number already exists.");
                    break;
                }
                case 4: {
                    Book b = findBook(askInt("Book ID: "));
                    System.out.println(b == null ? "No book with that ID."
                            : b.title + " is " + (b.available ? "AVAILABLE" : "ISSUED"));
                    break;
                }
                case 5:
                    searchTitle();
                    break;
                case 6:
                    System.out.println(issueBook(askInt("Book ID: "),
                            ask("Roll number: ").toUpperCase(), askDate("Issue date")));
                    break;
                case 7:
                    System.out.println(returnBook(askInt("Book ID: "), askDate("Return date")));
                    break;
                case 8:
                    report();
                    break;
                case 9:
                    dailyActivity();
                    break;
                case 0:
                    System.out.println("Goodbye!");
                    return;
                default:
                    System.out.println("Invalid choice.");
            }
        }
    }

    public static void main(String[] args) {
        new ShelfSense().run();
    }
}
